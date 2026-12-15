package dev.endless.client;

import dev.endless.player.ArsenalItems;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class ScoutBowRendering {
    @SubscribeEvent
    public static void drawFov(ComputeFovModifierEvent event) {
        var player = event.getPlayer();
        if (!player.getUseItem().is(ArsenalItems.SCOUT_BOW.get()) && !player.getUseItem().is(ArsenalItems.RIFT_BOW.get())) return;
        float draw = Math.min(player.getTicksUsingItem() / 20.0F, 1.0F);
        event.setNewFovModifier(event.getNewFovModifier() -
                event.getFovScale() * event.getFovModifier() * draw * draw * 0.15F);
    }

    @SubscribeEvent
    public static void hideOtherHand(RenderHandEvent event) {
        var state = event.getPlayerState();
        var avatar = state.avatarRenderState;
        if (avatar == null || !avatar.isUsingItem || event.getHand() == avatar.useItemHand) return;
        var hands = state.firstPersonHandsAndItems;
        var used = avatar.useItemHand == InteractionHand.MAIN_HAND ? hands.mainHandItem : hands.offHandItem;
        if (used.is(ArsenalItems.SCOUT_BOW.get()) || used.is(ArsenalItems.RIFT_BOW.get())) event.setCanceled(true);
    }

    private ScoutBowRendering() {}
}
