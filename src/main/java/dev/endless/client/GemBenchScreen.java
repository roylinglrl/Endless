package dev.endless.client;

import dev.endless.player.GemSockets;
import dev.endless.player.RolledGear;
import dev.endless.world.GemBenchMenu;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class GemBenchScreen extends AbstractContainerScreen<GemBenchMenu> {
    private static final Identifier ARROW = Identifier.withDefaultNamespace("container/villager/trade_arrow");

    public GemBenchScreen(GemBenchMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 186);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(ClientRegistries.MENU_SCREEN, Identifier.parse("endless:gem_bench"),
                () -> (MenuScreens.ScreenConstructor<GemBenchMenu, GemBenchScreen>) GemBenchScreen::new);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g) {
        super.extractBackground(g);
        int x = leftPos, y = topPos;
        ExpeditionUi.frame(g, x, y, imageWidth, imageHeight);
        for (var slot : menu.slots) {
            if (slot.isActive()) ExpeditionUi.slot(g, x + slot.x, y + slot.y);
        }
        if (menu.socketCount() > 0)
            g.blitSprite(GuiPipeline.TEXTURED, ARROW, x + 73, y + 35, 10, 9, 0xff888888);
    }

    @Override protected void extractLabels(GuiGraphicsExtractor g) {
        g.text(font, title, 8, 7, ExpeditionUi.INK, false);
        g.text(font, playerInventoryTitle, 8, 93, ExpeditionUi.INK, false);
        var gear = menu.getSlot(GemBenchMenu.GEAR);
        label(g, Component.translatable("bench.endless.gear"), gear.x + 8, 52, ExpeditionUi.INK);
        int count = menu.socketCount();
        if (count == 0) {
            if (gear.hasItem()) label(g, Component.translatable("bench.endless.none"), 119, 35, ExpeditionUi.INK);
            return;
        }
        int first = menu.getSlot(GemBenchMenu.SOCKET_START).x;
        int last = menu.getSlot(GemBenchMenu.SOCKET_START + count - 1).x;
        label(g, Component.translatable("bench.endless.sockets"), (first+last)/2+8, 52, ExpeditionUi.INK);
        var held = menu.getCarried();
        if (!held.isEmpty() && GemSockets.gemTier(held) > RolledGear.tier(menu.gear())
                && !GemSockets.looseEffects(held).isEmpty()) {
            int mx = g.mouseX()-leftPos, my = g.mouseY()-topPos;
            for (int i=0; i<count; i++) {
                var slot = menu.getSlot(GemBenchMenu.SOCKET_START+i);
                if (mx >= slot.x-1 && mx < slot.x+17 && my >= slot.y-1 && my < slot.y+17) {
                    g.setTooltipForNextFrame(font, Component.translatable("bench.endless.tier_limit",
                            RolledGear.tier(menu.gear())), g.mouseX(), g.mouseY());
                    break;
                }
            }
        }
    }

    private void label(GuiGraphicsExtractor g, Component text, int center, int y, int color) {
        g.text(font, text, center-font.width(text)/2, y, color, false);
    }
}
