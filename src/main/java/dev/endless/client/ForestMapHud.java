package dev.endless.client;

import dev.endless.ui.ForestMapSync;
import dev.endless.world.ForestChart;
import dev.endless.world.ForestMap;
import dev.endless.world.RoomLab;
import java.util.Locale;
import java.util.BitSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

@EventBusSubscriber(modid="endless",value=Dist.CLIENT)
public final class ForestMapHud {
    private static final Layer MINI=new Layer("forest_mini",true);
    private static final Layer LARGE=new Layer("forest_large",false);
    private static ForestMapSync current=ForestMapSync.CLEAR;

    private static BitSet completed=new BitSet();

    public static void progress(ForestMapSync.Progress packet) {
        if(current.chart()!=null && current.originX()==packet.originX() && current.originZ()==packet.originZ())
            completed=packet.completed();
    }

    public static void receive(ForestMapSync packet) {
        completed=new BitSet();
        MINI.clear();
        LARGE.clear();
        current=packet;
        dev.endless.world.CursedNight.setClientRegion(packet.originX(),packet.originZ(),packet.cursed());
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        receive(ForestMapSync.CLEAR);
    }

    private static boolean active() {
        var mc=Minecraft.getInstance();
        if(current.chart()==null || mc.player==null || mc.level==null || (mc.level.dimension()!=RoomLab.DIMENSION && mc.level.dimension()!=dev.endless.world.Arena.DIMENSION))
            return false;
        double x=mc.player.getX()-current.originX(),z=mc.player.getZ()-current.originZ();
        return x>=0 && z>=0 && x<ForestMap.SIZE && z<ForestMap.SIZE;
    }

    @SubscribeEvent public static void register(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR,Identifier.parse("endless:forest_map"),g->{
            var mc=Minecraft.getInstance();
            if(!active() || mc.gui.hud.isHidden() || mc.gui.screen()!=null) return;
            int size=Math.min(112,Math.min(g.guiWidth()/4,g.guiHeight()/3));
            int top=9;
            for (var effect : mc.player.getActiveEffects()) {
                if (effect.showIcon()) top=Math.max(top,effect.getEffect().value().isBeneficial()?31:57);
            }
            size=Math.min(size,g.guiHeight()-top-126);
            if(size>=48) MINI.draw(g,g.guiWidth()-size-9,top,size);
        });
    }

    static void expand() {
        if(active()) Minecraft.getInstance().gui.setScreen(new MapScreen());
    }

    private static final class Layer {
        private final String name;
        private TextureResources texture;
        private final boolean compact;
        private int size;
        Layer(String name,boolean compact) {
            this.name=name;
            this.compact=compact;
        }

        void clear() {
            if(texture!=null) texture.close();
            texture=null;
            size=0;
        }

        private void checks(GuiGraphicsExtractor g,int left,int top,int side) {
            var marks=current.chart().marks();
            int s=compact?1:Math.max(1,side/350);
            int offset=compact?2:4*s;
            for(int i=completed.nextSetBit(0);i>=0 && i<marks.size();i=completed.nextSetBit(i+1)) {
                var mark=marks.get(i);
                int x=Math.min(left+side-4*s,left+mark.left(side)+offset);
                int y=Math.min(top+side-3*s,top+mark.top(side)+offset);
                for(int border=1;border>=0;border--) {
                    int color=border==1?0xff102c24:0xff98ff87;
                    for(int j=-1;j<=3;j++) {
                        int u=x+j*s,v=y+(1-Math.abs(j))*s;
                        g.fill(u-border,v-border,u+s+border,v+s+border,color);
                    }
                }
            }
        }

        void draw(GuiGraphicsExtractor g,int left,int top,int side) {
            var mc=Minecraft.getInstance();
            if(size!=side) {
                int[] pixels=current.chart().pixels(side,compact);
                clear();
                try(var image=new NativeImage(side,side,false)) {
                    for(int i=0;i<pixels.length;i++) image.setPixel(i%side,i/side,pixels[i]);
                    texture=TextureResources.from2dImage(()->name,image);
                }
                size=side;
            }
            int right=left+side,bottom=top+side;
            g.fill(left-4,top-4,right+4,bottom+4,0xff211b18);
            g.fill(left-3,top-3,right+3,bottom+3,0xff9b7344);
            g.fill(left-3,top-3,right+3,top-2,0xffe6c486);
            g.fill(left-1,top-1,right+1,bottom+1,0xff202b26);
            g.blit(texture.textureView(),texture.sampler(),left,top,right,bottom,0f,1f,0f,1f);

            g.nextStratum();
            checks(g,left,top,side);
            float partial=mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            var pos=mc.player.getPosition(partial);
            int px=ForestChart.project(pos.x-current.originX(),side);
            int pz=ForestChart.project(pos.z-current.originZ(),side);
            g.nextStratum();
            var pose=g.pose();
            pose.pushMatrix();
            pose.translate(left+Math.clamp(px,0,side-1)+.5f,top+Math.clamp(pz,0,side-1)+.5f);
            // Minecraft yaw zero points south (+Z), positive yaw turns west.
            pose.rotate((float)Math.toRadians(mc.player.getViewYRot(partial)));
            pose.scale(compact?.82f:.72f);
            // Disjoint spans keep the translucent arrow at a uniform opacity even at the outline.
            int alpha=compact?0xff000000:0xa8000000;
            int outline=alpha|0x162237;
            g.fill(-5,-6,6,-5,outline);
            for(int i=0;i<5;i++) {
                int half=4-i,y=2*i-5;
                int outer=half+(i==0?1:2);
                g.fill(-outer,y,-half,y+2,outline);
                g.fill(-half,y,half+1,y+2,alpha|(i<2?0xa3ebff:0xffffff));
                g.fill(half+1,y,outer+1,y+2,outline);
            }
            g.fill(-1,5,2,6,outline);
            pose.popMatrix();
        }
    }

    private static final class MapScreen extends Screen {
        MapScreen() { super(Component.translatable("key.endless.forest_map")); }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void tick() { if(!active()) onClose(); }

        @Override public boolean keyPressed(KeyEvent key) {
            if(MenuKey.MAP.matches(key) && MenuKey.MAP.getKeyModifier().isActive(null)) {
                if(!key.repeat()) onClose();
                return true;
            }
            return super.keyPressed(key);
        }
        @Override public boolean mouseClicked(MouseButtonEvent event,boolean doubleClick) {
            if(MenuKey.MAP.matchesMouse(event) && MenuKey.MAP.getKeyModifier().isActive(null)) {
                onClose();
                return true;
            }
            return super.mouseClicked(event,doubleClick);
        }

        @Override public void extractRenderState(GuiGraphicsExtractor g) {
            super.extractRenderState(g);
            if(!active()) return;
            int side=Math.min(960,Math.min(width,height)-24);
            if(side<32) return;
            int left=(width-side)/2,top=(height-side)/2;
            LARGE.draw(g,left,top,side);
            ForestChart.Mark hover=null;
            double best=Math.max(6,side/70);
            for(var mark:current.chart().marks()) {
                double distance=Math.hypot(g.mouseX()-left-mark.left(side),g.mouseY()-top-mark.top(side));
                if(distance<best) { best=distance; hover=mark; }
            }
            if(hover!=null) {
                String kind="endless.map."+hover.symbol().name().toLowerCase(Locale.ROOT);
                var name=hover.feature()==ForestMap.Feature.BASIC?Component.translatable(kind):
                        Component.translatableWithFallback("endless.map.feature."+hover.feature().id,hover.feature().title);
                g.setTooltipForNextFrame(name,g.mouseX(),g.mouseY());
            }
        }
    }

    private ForestMapHud() {}
}
