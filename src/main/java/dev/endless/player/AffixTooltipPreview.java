package dev.endless.player;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Client tooltip entry point. Shared slots keep the exact item sent by the server. */
public final class AffixTooltipPreview {
    private record Cached(ItemStack source, boolean linked, ItemStack view) {}
    private static Cached last;

    public static ItemStack forViewer(ItemStack stack, Player player) {
        if (!(player instanceof LocalPlayer viewer) || !RolledGear.isRolled(stack)) return stack;
        boolean linked = AffixLink.enabled(viewer.connection.getConnection());
        var cached = last;
        if (cached != null && cached.linked == linked && ItemStack.matches(cached.source, stack)) {
            return cached.view == null ? stack : cached.view;
        }
        var roll = RolledGear.read(stack);
        var view = roll.contains(LinkedAffixRolls.ACTIVE) && roll.getBooleanOr(LinkedAffixRolls.ACTIVE, false) != linked
                ? LinkedAffixRolls.withMode(stack, roll, linked) : null;
        last = new Cached(stack.copy(), linked, view);
        return view == null ? stack : view;
    }

    private AffixTooltipPreview() {}
}
