package dev.combatoverhaul;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** One chain per player. Damage from ordinary wear must not interrupt a chain. */
public final class SwordChain {
    private ItemStack sword = ItemStack.EMPTY;
    private int slot, started, stage;
    private double nextBeat;
    private int expires;
    private ResourceKey<Level> dimension;

    public boolean holding(Player player) {
        return stage != 0 && player.isAlive() && !player.isSpectator()
                && dimension == player.level().dimension() && slot == player.getInventory().getSelectedSlot()
                && ItemStack.matchesIgnoringComponents(sword, player.getMainHandItem(), type -> type == DataComponents.DAMAGE);
    }

    public int next(Player player) {
        int elapsed = player.tickCount - started;
        return holding(player) && elapsed >= 0 && player.tickCount < expires ? stage % 3 + 1 : 1;
    }

    public void start(Player player, int newStage, SwingTiming timing) {
        int now = player.tickCount;
        // Carry the fractional beat only during an on-time chain. A late click starts a fresh beat.
        double beat = holding(player) && Math.abs(now - nextBeat) <= 1.5 ? nextBeat : now;
        nextBeat = beat + timing.period();
        expires = now + timing.chainWindow();
        sword = player.getMainHandItem().copy();
        slot = player.getInventory().getSelectedSlot();
        dimension = player.level().dimension();
        started = player.tickCount;
        stage = newStage;
    }

    public void correct(int authoritativeStage) { stage = authoritativeStage; }
    public void clear() { stage = 0; sword = ItemStack.EMPTY; }

    public long readyTick() { return Math.round(nextBeat); }
}
