package dev.endless.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.endless.ui.MenuNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class MenuKey {
    private static final KeyMapping.Category CATEGORY = new KeyMapping.Category(net.minecraft.resources.Identifier.fromNamespaceAndPath("endless","menu"));
    private static final KeyMapping OPEN = new KeyMapping("key.endless.open_menu", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYBOARD, InputConstants.KEY_G, CATEGORY);
    static final KeyMapping MAP = new KeyMapping("key.endless.forest_map", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYBOARD, InputConstants.KEY_M, CATEGORY);

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.registerCategory(CATEGORY);
        event.register(OPEN);
        event.register(MAP);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (MAP.consumeClick()) {
            while (MAP.consumeClick()) { }
            if (client.gui.screen() == null) ForestMapHud.expand();
        }
        if (OPEN.consumeClick()) {
            while (OPEN.consumeClick()) { /* Coalesce events queued in the same tick. */ }
            if (client.player != null && client.gui.screen() == null && client.getConnection() != null)
                ClientPacketDistributor.sendToServer(MenuNetwork.OpenMenu.INSTANCE);
        }
    }

    static boolean matches(KeyEvent event) { return OPEN.matches(event) && OPEN.getKeyModifier().isActive(null); }
    static boolean matches(MouseButtonEvent event) { return OPEN.matchesMouse(event) && OPEN.getKeyModifier().isActive(null); }
}
