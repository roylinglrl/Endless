package dev.endless.client;

import dev.endless.player.Mana;
import dev.endless.player.SpellCasting;
import dev.endless.player.StaffSpells;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import com.mojang.blaze3d.platform.InputConstants;

@EventBusSubscriber(modid="endless", value=Dist.CLIENT)
public final class SpellHud {
    private static int lastKeys = -1;
    private static boolean holding(Minecraft mc) {
        return mc.player != null && !mc.player.isSpectator() && mc.gui.screen() == null
                && StaffSpells.capacity(mc.player.getMainHandItem()) > 0;
    }

    private static void send(Minecraft mc, int delta) {
        int keys = (mc.hasControlDown() ? 1 : 0) | (mc.hasShiftDown() ? 2 : 0);
        if (delta != 0 || keys != lastKeys) {
            ClientPacketDistributor.sendToServer(new SpellCasting.Input(delta, keys));
            lastKeys = keys;
        }
    }
    @SubscribeEvent public static void key(InputEvent.Key e) {
        var mc = Minecraft.getInstance();
        if (e.getAction() != InputConstants.PRESS || !holding(mc)) return;
        switch (e.getKey()) {
            case InputConstants.KEY_LEFT, InputConstants.KEY_NUMPAD4 -> send(mc,-1);
            case InputConstants.KEY_RIGHT, InputConstants.KEY_NUMPAD6 -> send(mc,1);
        }
    }
    @SubscribeEvent public static void wheel(InputEvent.MouseScrollingEvent e) {
        var mc = Minecraft.getInstance();
        if (!holding(mc) || !mc.hasShiftDown() || e.getScrollDeltaY() == 0) return;
        e.setCanceled(true);
        if (e.getAccumulatedScrollY() != 0) send(mc, e.getAccumulatedScrollY() > 0 ? -1 : 1);
    }
    @SubscribeEvent public static void modifiers(ClientTickEvent.Pre event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || mc.gui.screen() != null
                || (!holding(mc) && StaffSpells.scroll(mc.player.getMainHandItem()) == null
                && StaffSpells.scroll(mc.player.getOffhandItem()) == null)) {
            lastKeys = -1;
            return;
        }
        send(mc,0);
    }
    @SubscribeEvent public static void beforeCast(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        if (event.isUseItem() && mc.player != null && StaffSpells.selected(mc.player.getItemInHand(event.getHand())) != null)
            send(mc,0);
    }

    @SubscribeEvent public static void register(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR,Identifier.parse("endless:spells"), SpellHud::draw);
    }
    private static void draw(GuiGraphicsExtractor g) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || mc.gui.hud.isHidden() || mc.gui.screen()!=null) return;
        var staff = mc.player.getMainHandItem();
        var skill = StaffSpells.selected(staff);
        if (skill == null) skill = StaffSpells.scroll(mc.player.getOffhandItem());
        if (skill == null) return;
        if (skill.target != StaffSpells.Target.FREE && skill.target != StaffSpells.Target.SELF)
            frame(mc, g, mc.player.getData(Mana.TARGET));
        var skills = StaffSpells.list(staff);
        int channel = mc.player.isUsingItem() && SpellCasting.isChannel(mc.player.getUseItem())
                ? mc.player.getUseItemRemainingTicks() : 0;
        long cooldown = mc.player.getData(Mana.READY) - mc.level.getGameTime();
        if (skills.isEmpty() && channel == 0 && cooldown <= 0) return;
        int cx = g.guiWidth()-51, cy = g.guiHeight()-(g.guiWidth()<405 ? 99 : 42);
        int selected = skills.indexOf(skill);
        for (int d=-2;d<=2;d++) {
            if (d != 0 && (d < -((skills.size()-1)/2) || d > skills.size()/2)) continue;
            var item = d == 0 ? skill : skills.get(Math.floorMod(selected+d,skills.size()));
            int x = cx+d*19, size = d == 0 ? 20 : 14;
            int r = size/2;
            g.fill(x-r-2,cy-r-2,x+r+2,cy+r+2,d == 0 ? 0xffffda85 : 0xbb635b80);
            g.fill(x-r-1,cy-r-1,x+r+1,cy+r+1,0xee17152b);
            g.blitSprite(GuiPipeline.TEXTURED,item.icon,x-r,cy-r,size,size);
        }
        if (cooldown > 0) {
            g.fill(cx-10,cy-10,cx+10,cy+10,0xb0100e19);
            String seconds = Long.toString((cooldown+19)/20);
            g.text(mc.font,seconds,cx-mc.font.width(seconds)/2,cy-4,0xffffffff,true);
        }
        if (channel > 0) {
            g.fill(cx-22,cy-17,cx+22,cy-14,0xe0221934);
            g.fill(cx-22,cy-17,cx+22-44*channel/SpellCasting.CHANNEL_TICKS,cy-14,0xffa7f2ff);
        }
        g.text(mc.font,skill.title(),cx-mc.font.width(skill.title())/2,cy+14,0xffffebbd,true);
    }
    private static void frame(Minecraft mc, GuiGraphicsExtractor g, int id) {
        if (id == 0) return;
        var entity = mc.level.getEntity(Math.abs(id));
        if (entity == null || !entity.isAlive()) return;
        var bounds = entity.getBoundingBox();
        int left=g.guiWidth(),right=0,top=g.guiHeight(),bottom=0;
        for (int i=0;i<8;i++) {
            var point = new Vec3((i&1)==0 ? bounds.minX : bounds.maxX, (i&2)==0 ? bounds.minY : bounds.maxY,
                    (i&4)==0 ? bounds.minZ : bounds.maxZ);
            if (point.subtract(mc.player.getEyePosition()).dot(mc.player.getLookAngle()) <= 0) return;
            var screen = mc.gameRenderer.projectPointToScreen(point);
            int x=(int)((screen.x+1)*.5*g.guiWidth()), y=(int)((1-screen.y)*.5*g.guiHeight());
            left=Math.min(left,x-2); right=Math.max(right,x+2);
            top=Math.min(top,y-2); bottom=Math.max(bottom,y+2);
        }
        int color = id < 0 ? 0xff81ee9a : 0xffffa5a5;
        int arm = Math.clamp((right-left)/4, 3, 10);
        for (int x : new int[]{left,right}) for (int y : new int[]{top,bottom}) {
            int dx=x==left?arm:-arm, dy=y==top?arm:-arm;
            g.fill(Math.min(x,x+dx),y,Math.max(x,x+dx)+1,y+1,color);
            g.fill(x,Math.min(y,y+dy),x+1,Math.max(y,y+dy)+1,color);
        }
    }
}
