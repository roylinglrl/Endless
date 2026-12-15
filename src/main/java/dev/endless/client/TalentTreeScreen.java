package dev.endless.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.endless.player.TalentTree;
import dev.endless.player.TalentTree.Node;
import dev.endless.ui.AdventureDialogs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import static dev.endless.ui.UiText.tr;

public final class TalentTreeScreen extends MenuScreen {
    private static final Identifier BACKDROP = Identifier.withDefaultNamespace("textures/gui/advancements/backgrounds/adventure.png");
    private static final Identifier LOCKED = Identifier.withDefaultNamespace("advancements/task_frame_unobtained");
    private static final Identifier LEARNED = Identifier.withDefaultNamespace("advancements/task_frame_obtained");
    private static final int GOLD = 0xffffd150, WHITE = 0xffffffff;
    private static final double NORMAL = .50;
    private static final Pattern KEYWORDS = Pattern.compile(
            "([+\\-]?\\d+(?:\\.\\d+)?(?:%|/s|秒|分钟|枚|个|份|次|点|层|格|级)?)"
            + "|(金币|绿宝石|折扣|减免|售价|商人)"
            + "|(法术卷轴|卷轴|魔力|法力|法术|法杖|魔晶|符文)"
            + "|(攻击伤害|移动速度|移速|生命|材料|宝箱|战利品|护甲|药水|食物|脱战)");
    private final long navigation;
    private TalentTree tree;
    private final Map<String, ItemStack> icons = new HashMap<>();
    private final List<Node> visible = new ArrayList<>();
    private final int[] xs, ys;
    private int left, top, right, bottom, cx, cy;
    private double zoom, panX, panY, startX, startY, startPanX, startPanY;
    private boolean pressed, dragged, returning, dirty = true;
    private Node firstClick;
    private long firstClickTime;

    private TalentTreeScreen(long id, List<Integer> learned) {
        super(tr("talent_tree"));
        navigation = id;
        tree = new TalentTree(learned);
        int max = TalentTree.NODES.keySet().stream().mapToInt(Integer::intValue).max().orElseThrow();
        xs = new int[max+1];
        ys = new int[max+1];
        for (Node n : TalentTree.NODES.values()) {
            icons.computeIfAbsent(n.item(), key -> {
                var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(key));
                return (item == null || item == Items.AIR ? Items.PAPER : item).getDefaultInstance();
            });
        }
    }

    public static void receive(long id, List<Integer> learned, boolean opening) {
        var gui = Minecraft.getInstance().gui;
        if (opening) gui.setScreen(new TalentTreeScreen(id, learned));
        else if (gui.screen() instanceof TalentTreeScreen screen && screen.navigation == id)
            screen.tree = new TalentTree(learned);
    }

    @Override protected void init() {
        int margin = Math.clamp((height-230)/10, 3, 24);
        left = 9 + Math.clamp((width-310)/12, 3, 48);
        right = width-left;
        top = margin+21;
        bottom = height-margin-9;
        cx = width/2;
        cy = (top+bottom)/2;
        dirty = true;
        firstClick = null;
        pressed = false;
        zoom = zoom == 0 ? initialZoom() : Math.max(fit(), zoom);
    }

    // Fit the five keystones around the origin without shrinking the item icons on tall displays.
    private double initialZoom() { return Math.clamp((bottom-top-12)/872.0, .36, NORMAL); }

    private double fit() { return Math.min(NORMAL, (Math.min(right-left,bottom-top)-10)/4720.0); }

    private boolean inTree(double x,double y) {
        return x>=left && x<right && y>=top && y<bottom;
    }

    private void constrain() {
        panX = Math.clamp(panX,-2320,2320);
        panY = Math.clamp(panY,-2320,2320);
        dirty = true;
        firstClick = null;
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (dy==0 || !inTree(x,y)) return false;
        double next = Math.clamp(zoom*Math.pow(1.19,Math.clamp(dy,-3,3)), fit(), .89);
        panX += (x-cx)*(1/zoom-1/next);
        panY += (y-cy)*(1/zoom-1/next);
        zoom = next;
        if (zoom == fit()) panX = panY = 0;
        pressed = false;
        constrain();
        return true;
    }

    @Override boolean handleKey(KeyEvent key) {
        if (key.key()==InputConstants.KEY_HOME) {
            panX = panY = 0;
            zoom = initialZoom();
            constrain();
            return true;
        }
        return super.handleKey(key);
    }

    @Override boolean handleClick(MouseButtonEvent e, boolean twice) {
        if (!inTree(e.x(),e.y()) || !e.isLeftMouse()) firstClick = null;
        if (!inTree(e.x(),e.y())) return super.handleClick(e,twice);
        if (e.isLeftMouse()) {
            pressed = true;
            dragged = false;
            startX = e.x(); startY = e.y();
            startPanX = panX; startPanY = panY;
        } else if (e.isRightMouse() && !pressed) {
            Node n = hit(e.x(),e.y());
            if (n != null && tree.refundable(n.id()))
                ClientPacketDistributor.sendToServer(new AdventureDialogs.TreeChange(navigation,n.id(),false));
        }
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy) {
        if (!pressed) return super.mouseDragged(e,dx,dy);
        if (Math.hypot(e.x()-startX,e.y()-startY)>2) dragged=true;
        if (dragged) {
            panX=startPanX-(e.x()-startX)/zoom;
            panY=startPanY-(e.y()-startY)/zoom;
            constrain();
        }
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent e) {
        if (!pressed || !e.isLeftMouse()) return super.mouseReleased(e);
        pressed=false;
        Node n=hit(e.x(),e.y());
        if (dragged || Math.hypot(e.x()-startX,e.y()-startY)>2 || n==null
                || n!=hit(startX,startY) || !tree.available(n.id())) {
            firstClick=null;
            return true;
        }
        long now=Util.getMillis();
        if (n==firstClick && now-firstClickTime<=300) {
            firstClick=null;
            ClientPacketDistributor.sendToServer(new AdventureDialogs.TreeChange(navigation,n.id(),true));
        } else {
            firstClick=n;
            firstClickTime=now;
        }
        return true;
    }

    private void project() {
        if (!dirty) return;
        dirty=false;
        visible.clear();
        for (Node n:TalentTree.NODES.values()) {
            int x=xs[n.id()]=cx+(int)Math.round((n.x()-panX)*zoom);
            int y=ys[n.id()]=cy+(int)Math.round((n.y()-panY)*zoom);
            if (x>=left-26 && x<=right+26 && y>=top-26 && y<=bottom+26) visible.add(n);
        }
    }

    private int half(Node n) {
        int base=n.size()==110?21:n.size()==60?12:10;
        return Math.clamp((int)Math.round(base*zoom/NORMAL),n.size()==110?2:1,n.size()==110?24:13);
    }

    private Node hit(double x,double y) {
        if (!inTree(x,y) || pressed && dragged) return null;
        project();
        Node best=null;
        double dist=Double.MAX_VALUE;
        for (Node n:visible) {
            double dx=Math.abs(x-xs[n.id()]), dy=Math.abs(y-ys[n.id()]);
            double d=dx*dx+dy*dy;
            if (Math.max(dx,dy)<=Math.max(2,half(n)) && d<dist) { best=n; dist=d; }
        }
        return best;
    }

    private void edge(GuiGraphicsExtractor g,TalentTree.Link link) {
        int a=link.a().id(), b=link.b().id();
        int x=xs[a], y=ys[a], u=xs[b], v=ys[b];
        if (Math.max(x,u)<left || Math.min(x,u)>=right || Math.max(y,v)<top || Math.min(y,v)>=bottom) return;
        boolean on=tree.lit(a)&&tree.lit(b);
        var pose=g.pose();
        pose.pushMatrix();
        pose.translate(x,y);
        pose.rotate((float)Math.atan2(v-y,u-x));
        int len=(int)Math.round(Math.hypot(u-x,v-y));
        int thickness=on && zoom>=.12?2:1;
        if (zoom>=.20) g.fill(0,-thickness,len,2,0xff10100f);
        g.fill(0,1-thickness,len,1,on?GOLD:zoom>=.20?0xffa6a59c:0xff777770);
        pose.popMatrix();
    }

    private void square(GuiGraphicsExtractor g,Node n,boolean hovered) {
        int x=xs[n.id()], y=ys[n.id()], h=half(n);
        boolean on=tree.lit(n.id());
        if (hovered) g.outline(x-h-1,y-h-1,h*2+2,h*2+2,WHITE);
        if (h<3) {
            // Clip the corners of tiny markers so adjacent tips remain distinct.
            int rim=on?0xffc98b21:0xff282621;
            g.fill(x-h,y-h+1,x+h+1,y+h,rim);
            g.fill(x-h+1,y-h,x+h,y+h+1,rim);
            g.fill(x-h+1,y-h+1,x+h,y+h,on?GOLD:0xffb1aaa0);
            if (on) g.fill(x-h+1,y-h+1,x+h,y-h+2,0xfffff4ad);
            return;
        }
        g.blitSprite(GuiPipeline.TEXTURED,on?LEARNED:LOCKED,x-h,y-h,h*2,h*2);
        int size=Math.min(h*2-(h<8?2:4),n.size()==110?32:16);
        var pose=g.pose();
        pose.pushMatrix();
        pose.translate(x-size/2,y-size/2);
        pose.scale(size/16f,size/16f);
        g.item(icons.get(n.item()),0,0);
        pose.popMatrix();
    }

    private void tooltip(GuiGraphicsExtractor g,Node n) {
        boolean lit=tree.lit(n.id()), available=tree.available(n.id());
        var lines=new ArrayList<FormattedCharSequence>();
        var titleLine=Component.literal(n.name()).withColor(lit?GOLD:WHITE);
        titleLine.append("  ").append(tr(lit?"tree_lit":available?"tree_ready":"tree_locked")
                .withColor(lit?0x80e27c:available?0xffda72:0x999999));
        int wrap=Math.min(238,Math.max(120,Math.max(g.mouseX(),width-g.mouseX())-24));
        lines.addAll(font.split(titleLine,wrap));
        if (n.id()!=TalentTree.ROOT) {
            String text=n.effect();
            var effect=Component.empty().withColor(0xc5c5c5);
            var match=KEYWORDS.matcher(text);
            int end=0;
            while (match.find()) {
                int color=match.group(1)!=null?0x72f993:match.group(2)!=null?0xffce54:
                        match.group(3)!=null?0xc8a0ff:0x78dcff;
                effect.append(text.substring(end,match.start()));
                effect.append(Component.literal(match.group()).withColor(color));
                end=match.end();
            }
            effect.append(text.substring(end));
            lines.addAll(font.split(effect,wrap));
        }
        g.setTooltipForNextFrame(lines,g.mouseX(),g.mouseY());
    }

    @Override public void extractBackground(GuiGraphicsExtractor g) {
        super.extractBackground(g);
        project();
        ExpeditionUi.frame(g,left-9,top-21,right-left+18,bottom-top+30);
        ExpeditionUi.title(g,font,title,left,right,top-10,ExpeditionUi.INK);
        ExpeditionUi.inset(g,left-1,top-1,right-left+2,bottom-top+2,0xff383838);
        g.enableScissor(left,top,right,bottom);
        int u=Math.floorMod(left-xs[TalentTree.ROOT],32);
        int v=Math.floorMod(top-ys[TalentTree.ROOT],32);
        g.blit(GuiPipeline.TEXTURED,BACKDROP,left,top,u,v,right-left,bottom-top,32,32);
        g.fill(left,top,right,bottom,0xb00b1014);
        for (var link:TalentTree.LINKS) edge(g,link);
        g.nextStratum();
        Node hover=hit(g.mouseX(),g.mouseY());
        for (Node n:visible) square(g,n,n==hover);
        g.disableScissor();
        g.nextStratum();
        if (hover!=null) tooltip(g,hover);
    }

    @Override boolean waiting() { return returning; }
    void dismiss(long id) { if (navigation==id) minecraft.gui.setScreen(null); }

    @Override public void onClose() {
        if (returning) return;
        if (minecraft.getConnection()==null) { super.onClose(); return; }
        returning=true;
        ClientPacketDistributor.sendToServer(new AdventureDialogs.Choice(navigation,0,""));
    }

    @Override public void removed() {
        if (!returning && minecraft.getConnection()!=null)
            ClientPacketDistributor.sendToServer(new AdventureDialogs.Choice(navigation,-1,""));
        super.removed();
    }
}
