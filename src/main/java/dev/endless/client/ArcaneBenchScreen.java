package dev.endless.client;

import dev.endless.player.StaffSpells;
import dev.endless.world.ArcaneBenchMenu;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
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
public final class ArcaneBenchScreen extends AbstractContainerScreen<ArcaneBenchMenu> {
    private Button write;
    private final Button[] erase = new Button[4];

    public ArcaneBenchScreen(ArcaneBenchMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 201);
    }
    @SubscribeEvent public static void register(RegisterEvent event) {
        event.register(ClientRegistries.MENU_SCREEN, Identifier.parse("endless:arcane_bench"),
                () -> (MenuScreens.ScreenConstructor<ArcaneBenchMenu, ArcaneBenchScreen>) ArcaneBenchScreen::new);
    }

    @Override protected void init() {
        super.init();
        write = addRenderableWidget(Button.builder(Component.translatable("bench.endless.write"), b -> send(0))
                .bounds(leftPos+104,topPos+24,58,20).build());
        for (int i=1;i<=4;i++) {
            int slot = i;
            erase[i-1] = addRenderableWidget(Button.builder(Component.translatable("bench.endless.erase"), b -> {
                var skills = StaffSpells.list(menu.staff());
                if (slot < skills.size()) send(1 + skills.get(slot).ordinal());
            }).bounds(leftPos, topPos+86, 30, 16).build());
        }
        containerTick();
    }
    private void send(int button) {
        if (minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }
    private int center(int i) { return 88 + (2*i - StaffSpells.capacity(menu.staff()) + 1)*16; }
    @Override protected void containerTick() {
        write.active = menu.canWrite();
        int count = StaffSpells.list(menu.staff()).size();
        for (int i=1;i<=4;i++) {
            erase[i-1].setVisible(i < count);
            erase[i-1].setX(leftPos + center(i) - 15);
        }
    }
    @Override public void extractBackground(GuiGraphicsExtractor g) {
        super.extractBackground(g);
        ExpeditionUi.frame(g, leftPos, topPos, imageWidth, imageHeight);
        for (var slot : menu.slots) ExpeditionUi.slot(g, leftPos + slot.x, topPos + slot.y);
    }
    @Override protected void extractLabels(GuiGraphicsExtractor g) {
        g.text(font, title, 8, 7, ExpeditionUi.INK, false);
        g.text(font, playerInventoryTitle, 8, 107, ExpeditionUi.INK, false);
        ExpeditionUi.title(g,font,Component.translatable("bench.endless.staff"),8,52,52,ExpeditionUi.INK);
        ExpeditionUi.title(g,font,Component.translatable("bench.endless.scroll"),52,96,52,ExpeditionUi.INK);
        var skills = StaffSpells.list(menu.staff());
        int capacity = StaffSpells.capacity(menu.staff());
        if (capacity == 0) return;
        var count = Component.literal(skills.size()+"/"+capacity);
        g.text(font,count,168-font.width(count),7,ExpeditionUi.INK,false);
        for (int i=0;i<capacity;i++) {
            int x = center(i);
            ExpeditionUi.inset(g,x-11,62,22,22,i == 0 ? 0xff685533 : 0xff36344e);
            if (i >= skills.size()) continue;
            var skill = skills.get(i);
            g.blitSprite(GuiPipeline.TEXTURED,skill.icon,x-8,65,16,16);
            if (Math.abs(g.mouseX()-leftPos-x)<11 && Math.abs(g.mouseY()-topPos-73)<11)
                g.setTooltipForNextFrame(font,skill.title(),g.mouseX(),g.mouseY());
        }
    }
}
