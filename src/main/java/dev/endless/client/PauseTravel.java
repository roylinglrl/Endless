package dev.endless.client;

import dev.endless.ui.MenuNetwork;
import dev.endless.world.Arena;
import dev.endless.world.Hub;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class PauseTravel {
    @SubscribeEvent
    public static void addTravelButton(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pause) || !pause.showsPauseMenu()) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.level.dimension().equals(Hub.DIMENSION)
                || client.level.dimension().equals(Arena.DIMENSION)) return;
        var resume = event.getListenersList().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getMessage().equals(Component.translatable("menu.returnToGame"))).findFirst().orElse(null);
        if (resume == null) return;

        // Share the vanilla row so the entry remains reachable at every GUI scale.
        int originalWidth = resume.getWidth();
        int half = (originalWidth - 4) / 2;
        resume.setWidth(half);
        event.addListener(Button.builder(Component.translatable("endless.travel.return_to_city"), b -> {
            b.active = false;
            pause.onClose();
            ClientPacketDistributor.sendToServer(MenuNetwork.ReturnToCity.INSTANCE);
        }).bounds(resume.getX() + half + 4, resume.getY(), originalWidth - half - 4, resume.getHeight()).build());
    }

    private PauseTravel() {}
}
