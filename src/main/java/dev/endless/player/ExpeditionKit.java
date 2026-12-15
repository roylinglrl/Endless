package dev.endless.player;

import net.minecraft.nbt.ListTag;
import dev.endless.mixin.PlayerListSave;
import dev.endless.ui.Codex;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.item.component.CustomData;

public final class ExpeditionKit {
    private static final String KEY = "endless:original_inventory";
    private static final String MIGRATED = "endless:starter_kits_migrated";
    private static final String STARTING_ITEM = "endless:starting_item";

    private ExpeditionKit() {}

    static boolean isStartingItem(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(STARTING_ITEM);
    }

    private static ItemStack issue(ServerPlayer player, ItemStack template, SplittableRandom random) {
        if (template.isEmpty()) return ItemStack.EMPTY;
        var stack = RolledGear.startingItem(player, template, random);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(STARTING_ITEM, true));
        issueContents(player, stack, DataComponents.CONTAINER, random);
        issueContents(player, stack, DataComponents.BUNDLE_CONTENTS, random);
        return stack;
    }

    private static <T extends ContainerComponent<T>> void issueContents(ServerPlayer player, ItemStack stack,
                                                                       DataComponentType<T> type, SplittableRandom random) {
        var contents = stack.get(type);
        if (contents != null && contents.size() > 0)
            stack.set(type, contents.copyWithContents(contents.itemCopies().map(item -> issue(player, item, random))));
    }

    public static void savePlayer(ServerPlayer player) {
        ((PlayerListSave) player.level().getServer().getPlayerList()).endless$savePlayer(player);
    }

    public static boolean hasKit(ServerPlayer player) {
        return player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).contains(KEY);
    }

    static CompoundTag backup(ServerPlayer player) {
        var persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (!persistent.getCompound(KEY).isPresent()) throw new IllegalStateException("没有进行中的远征");
        return persistent.getCompoundOrEmpty(KEY);
    }

    static SplittableRandom gearRandom(ServerPlayer player, long source) {
        var backup = backup(player);
        // Older active expeditions receive a personal seed on their first new offer.
        if (!backup.getLong("gear_seed").isPresent()) backup.putLong("gear_seed", player.getRandom().nextLong());
        return new SplittableRandom(backup.getLongOr("gear_seed", 0L) ^ source);
    }

    static SplittableRandom roomRandom(ServerPlayer player, long runSeed, long source) {
        // gear_seed already includes the expedition seed. Mix it before combining the two streams.
        return gearRandom(player, new SplittableRandom(runSeed).nextLong() ^ source);
    }

    public static boolean hasReward(ServerPlayer player, int depth) {
        if (depth < 0) return false;
        var persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var backup = persistent.getCompoundOrEmpty(KEY);
        return backup.getCompoundOrEmpty("claimed_rooms").getBooleanOr(Integer.toString(depth),false)
                || depth < 4 && (backup.getIntOr("rewarded", 0) & (1 << depth)) != 0;
    }

    public static void migrateLegacy(ServerPlayer player, boolean hasPastEarnings) {
        var data = player.getPersistentData();
        var persistent = data.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (persistent.getBooleanOr(MIGRATED, false)) return;
        persistent.putBoolean(MIGRATED, true);
        data.put(Player.PERSISTED_NBT_TAG, persistent);
        if (hasPastEarnings) Codex.discoverStarterKit(player);
    }

    /** Reconnection never issues starting items or replaces the original inventory snapshot. */
    public static boolean resume(ServerPlayer player) {
        CompoundTag persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var backup = persistent.getCompoundOrEmpty(KEY);
        if (!persistent.getCompound(KEY).isPresent()) return false;
        if (!backup.contains("kit_id")) Codex.discoverStarterKit(player);
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var item = inventory.getItem(slot);
            if (!item.isEmpty()) Codex.discoverGear(player, item);
        }
        return true;
    }

    public static void start(ServerPlayer player, StarterKits.Kit choice) {
        start(player, choice, player.getRandom().nextLong());
    }

    public static void start(ServerPlayer player, StarterKits.Kit choice, long gearSeed) {
        CompoundTag persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (persistent.contains(KEY)) return;
        var kit = StarterKits.selected(player);
        if (choice == null || kit == null || !kit.id().equals(choice.id())) {
            throw new IllegalStateException("请先选择初始套装");
        }
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();

        Inventory inventory = player.getInventory();
        var grid = player.inventoryMenu.getCraftSlots();
        List<ItemStack> items = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) items.add(inventory.getItem(slot));
        for (int slot = 0; slot < grid.getContainerSize(); slot++) items.add(grid.getItem(slot));
        items.add(player.inventoryMenu.getCarried());

        // Encode everything before moving any stack. The snapshot and new inventory share the player's save.
        var encoded = new ListTag();
        for (var stack : items) encoded.add(SavedStacks.save(player,stack));
        CompoundTag backup = new CompoundTag();
        backup.putLong("gear_seed", gearSeed);
        var rolls = new SplittableRandom(gearSeed);
        var equipped = ArsenalItems.prepareLoadout(player, kit.entries(), rolls).stream().map(entry -> new StarterKits.Entry(entry.slot(),
                issue(player, entry.stack(), rolls))).toList();
        backup.put("stacks", encoded);
        backup.putInt("selected", inventory.getSelectedSlot());
        backup.putString("kit_id", kit.id().toString());
        persistent.put(KEY, backup);
        persistent.putBoolean(MIGRATED, true);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persistent);
        ExpeditionReport.begin(player);

        grid.clearContent();
        player.inventoryMenu.getResultSlot().set(ItemStack.EMPTY);
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        inventory.clearContent();
        for (var entry : equipped) {
            var stack = entry.stack();
            inventory.setItem(entry.slot(), stack);
            Codex.discoverGear(player, stack);
        }
        inventory.setSelectedSlot(0);
        player.connection.send(new ClientboundSetHeldSlotPacket(0));
        inventory.setChanged();
        player.inventoryMenu.broadcastFullState();
    }

    public static void restore(ServerPlayer player) {
        CompoundTag persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (!persistent.contains(KEY)) return;
        CompoundTag backup = persistent.getCompoundOrEmpty(KEY);
        var items = backup.getListOrEmpty("stacks").stream().map(tag -> SavedStacks.readStrict(player,tag)).toList();
        Inventory inventory = player.getInventory();
        var grid = player.inventoryMenu.getCraftSlots();
        int slots = items.size() - grid.getContainerSize() - 1;
        int selected = backup.getIntOr("selected", 0);
        if (!backup.getInt("selected").isPresent() || (slots != Inventory.SLOT_OFFHAND + 1 && slots != inventory.getContainerSize()) || !Inventory.isHotbarSlot(selected)) {
            throw new IllegalStateException("Invalid saved expedition inventory");
        }
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++)
            inventory.setItem(slot, slot < slots ? items.get(slot) : ItemStack.EMPTY);
        for (int slot = 0; slot < grid.getContainerSize(); slot++) grid.setItem(slot, items.get(slots + slot));
        player.inventoryMenu.setCarried(items.getLast());
        inventory.setSelectedSlot(selected);
        player.connection.send(new ClientboundSetHeldSlotPacket(selected));
        inventory.setChanged();
        player.inventoryMenu.slotsChanged(grid);
        player.inventoryMenu.broadcastFullState();
        persistent.remove(KEY);
    }

}
