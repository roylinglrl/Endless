package dev.endless.player;

import dev.endless.run.RunStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The world records earnings once. Each player's save records how many have already reached their inventory. */
public final class Emeralds {
    private static final String REDEEMED = "endless:redeemed_emeralds";

    public static long uncollected(ServerPlayer player, RunStore store) {
        long earned = Math.addExact(store.earnedEmeralds(player.getUUID()), Research.account(player).getLongOr("converted", 0L));
        long redeemed = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getLongOr(REDEEMED, 0L);
        return Math.max(0, earned - redeemed);
    }

    static void credit(ServerPlayer player, long amount) {
        if (amount < 0) throw new IllegalArgumentException("Negative emerald earnings");
        var account = Research.account(player);
        account.putLong("converted", Math.addExact(account.getLongOr("converted", 0L), amount));
    }

    public static long balance(ServerPlayer player, RunStore store) {
        long pending = uncollected(player, store);
        long carried = player.getInventory().countItem(Items.EMERALD);
        return pending > Long.MAX_VALUE - carried ? Long.MAX_VALUE : pending + carried;
    }

    private static void redeem(ServerPlayer player, long amount) {
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        data.putLong(REDEEMED, Math.addExact(data.getLongOr(REDEEMED, 0L), amount));
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }

    /** Fill real stacks as space allows. Overflow remains payable or collectible after freeing a slot. */
    public static void collect(ServerPlayer player, RunStore store) {
        if (store.active(player.getUUID()) != null || ExpeditionKit.hasKit(player)) return;
        long pending = uncollected(player, store);
        if (pending == 0) return;
        var inventory = player.getInventory();
        var emerald = new ItemStack(Items.EMERALD);
        long left = pending;
        // Stack first. Only merge into offhand if the player already keeps emeralds there.
        for (int slot = 0; slot <= Inventory.SLOT_OFFHAND && left > 0; slot++) {
            if (slot >= Inventory.INVENTORY_SIZE && slot != Inventory.SLOT_OFFHAND) continue;
            var stack = inventory.getItem(slot);
            if (!ItemStack.isSameItemSameComponents(stack, emerald)) continue;
            int amount = (int)Math.min(left, Math.max(0, inventory.getMaxStackSize(stack) - stack.getCount()));
            stack.grow(amount);
            left -= amount;
        }
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE && left > 0; slot++) {
            if (!inventory.getItem(slot).isEmpty()) continue;
            int amount = (int)Math.min(left, inventory.getMaxStackSize(emerald));
            inventory.setItem(slot, emerald.copyWithCount(amount));
            left -= amount;
        }
        if (left == pending) return;
        redeem(player, pending - left);
        save(player);
    }

    /** The grant updates player NBT only, so the grant, original items and payment reach disk together. */
    public static void spend(ServerPlayer player, RunStore store, int price, Runnable grant) {
        if (price < 0) throw new IllegalArgumentException("Negative emerald price");
        if (store.active(player.getUUID()) != null || ExpeditionKit.hasKit(player))
            throw new IllegalStateException("冒险中无法使用绿宝石购买");
        if (balance(player, store) < price) throw new IllegalStateException("绿宝石不足");
        grant.run();
        var inventory = player.getInventory();
        int remaining = price;
        for (int slot = 0; slot < inventory.getContainerSize() && remaining > 0; slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.is(Items.EMERALD)) continue;
            int amount = Math.min(stack.getCount(), remaining);
            inventory.removeItem(slot, amount);
            remaining -= amount;
        }
        if (remaining > 0) redeem(player, remaining);
        save(player);
    }

    private static void save(ServerPlayer player) {
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        ExpeditionKit.savePlayer(player);
    }

    private Emeralds() {}
}
