package dev.endless.player;

import dev.endless.run.RunStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Loot tables, saved shop quotes and older runs use the original gold denomination. */
public final class DungeonCoins {
    private DungeonCoins() {}
    public static final int VALUE = 3;

    public static int price(int units) {
        return Math.ceilDiv(units, VALUE);
    }

    public static int reward(int units) {
        return units <= 0 ? 0 : Math.max(1, Math.round(units / (float) VALUE));
    }

    public static ItemStack stack(int count) {
        return new ItemStack(ArsenalItems.GOLD_COIN.get(), count);
    }

    public static int count(ServerPlayer player) {
        return player.getInventory().countItem(ArsenalItems.GOLD_COIN.get());
    }

    // Check the entire reward first, including custom events worth more than one stack.
    private static int capacity(ServerPlayer player) {
        var inventory = player.getInventory();
        var coin = stack(1);
        int space = 0;
        for (int i = 0; i <= Inventory.SLOT_OFFHAND; i++) {
            if (i >= Inventory.INVENTORY_SIZE && i != Inventory.SLOT_OFFHAND) continue;
            var current = inventory.getItem(i);
            if (current.isEmpty() && i != Inventory.SLOT_OFFHAND) space += inventory.getMaxStackSize(coin);
            else if (ItemStack.isSameItemSameComponents(current, coin))
                space += Math.max(0, inventory.getMaxStackSize(coin) - current.getCount());
        }
        return space;
    }

    public static void grant(ServerPlayer player, int coins) {
        if (coins > capacity(player)) throw new IllegalStateException("背包空间不足");
        for (int left = coins; left > 0; left -= 64)
            RoomRewards.giveItem(player, stack(Math.min(64, left)));
    }

    public static void spend(ServerPlayer player, int coins) {
        if (coins < 0) throw new IllegalArgumentException("Negative price");
        if (count(player) < coins) throw new IllegalStateException("金币不足");
        var inventory = player.getInventory();
        for (int slot = 0; coins > 0 && slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot).is(ArsenalItems.GOLD_COIN.get()))
                coins -= inventory.removeItem(slot, coins).getCount();
        }
        inventory.setChanged();
        player.containerMenu.broadcastChanges();
    }

    // Save the physical coins and the target remainder together. A retry after an interrupted
    // store write can then finish the conversion without handing out a second stack.
    public static void migrate(ServerPlayer player, RunStore store) {
        var id = player.getUUID();
        int units = store.active(id).gold(id);
        if (units < VALUE) return;
        var backup = ExpeditionKit.backup(player);
        String key = "legacy_gold_remainder";
        int remainder = backup.getIntOr(key, units);
        if (remainder == units) {
            int coins = Math.min(units / VALUE, capacity(player));
            if (coins == 0) return;
            grant(player, coins);
            remainder -= coins * VALUE;
            backup.putInt(key, remainder);
            ExpeditionKit.savePlayer(player);
        }
        store.setLegacyRemainder(id, remainder);
    }
}
