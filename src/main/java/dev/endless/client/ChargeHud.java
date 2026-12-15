package dev.endless.client;

import dev.endless.player.Mana;
import dev.endless.player.StormState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

@EventBusSubscriber(modid="endless", value=Dist.CLIENT)
public final class ChargeHud {
    private static final Identifier MANA_FULL=Identifier.parse("endless:hud/mana_full");
    private static final Identifier MANA_EMPTY=Identifier.parse("endless:hud/mana_empty");
    private static final Identifier FULL=Identifier.parse("endless:hud/charge_full");
    private static final Identifier EMPTY=Identifier.parse("endless:hud/charge_empty");
    @SubscribeEvent public static void register(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR,Identifier.parse("endless:charge"), g-> {
            var mc=Minecraft.getInstance();
            if(mc.player==null || mc.player.isSpectator() || mc.gui.hud.isHidden()) return;
            int mana=mc.player.getData(Mana.DISPLAY);
            if (mana>=0) {
                int width=Mana.MAX*8-1;
                int left=g.guiWidth()/2-125-width;
                int top=g.guiHeight()-16;
                if (left<5) {
                    left=5;
                    top-=56;
                }
                for (int i=0;i<Mana.MAX;i++)
                    g.blitSprite(GuiPipeline.TEXTURED,i<mana?MANA_FULL:MANA_EMPTY,left+i*8,top,7,9);
            }
            int charge=mc.player.getData(StormState.CHARGE);
            if(charge<=0) return;
            // Leave room for the hotbar's off-hand slot on either side.
            int x = g.guiWidth()/2+125, y = g.guiHeight()-16;
            if (x+75>g.guiWidth()) {
                x = g.guiWidth()-76;
                y -= 56;
            }
            for(int i=0;i<10;i++) g.blitSprite(GuiPipeline.TEXTURED,i<charge?FULL:EMPTY,x+i*7,y,6,9);
        });
    }
}
