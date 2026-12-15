package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.ui.Codex;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = "endless")
public final class RoomRewards {
    private static final ResourceKey<LootTable> SUPPLIES = ResourceKey.create(Registries.LOOT_TABLE,
            Identifier.fromNamespaceAndPath("endless", "chests/room_supplies"));
    private static final String RELIC = "endless:reward_relic";
    public static final int CHEST_SIZE = 27;

    // Outstanding choices saved by the former reward dialog become contents of the player's first chest.
    private record Offer(List<ItemStack> items, List<RunRelics.Relic> relics) {
        static final Codec<Offer> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.CODEC.listOf().fieldOf("items").forGetter(Offer::items),
                RunRelics.Relic.CODEC.listOf().fieldOf("relics").forGetter(Offer::relics)
        ).apply(i, Offer::new));
    }

    private RoomRewards() {}

    public record Chest(SimpleContainer slots, ItemStack cursor) {}

    private static String chestKey(int depth) { return "reward_chest_" + depth; }

    public static boolean hasRemainder(ServerPlayer player, int depth) {
        return ExpeditionKit.hasKit(player) && ExpeditionKit.backup(player).contains(chestKey(depth));
    }

    public static Chest contents(ServerPlayer player, long seed, int depth, String room, BlockPos pos, int coins) {
        var backup = ExpeditionKit.backup(player);
        var slots = new SimpleContainer(CHEST_SIZE);
        if (hasRemainder(player, depth)) {
            var saved = backup.getCompoundOrEmpty(chestKey(depth));
            for (int i = 0; i < CHEST_SIZE; i++) {
                String key = Integer.toString(i);
                if (saved.contains(key)) {
                    var item = SavedStacks.readStrict(player, saved.get(key));
                    if (!ArsenalItems.retired(item)) slots.setItem(i, item);
                }
            }
            return new Chest(slots, saved.contains("cursor") ? SavedStacks.readStrict(player, saved.get("cursor")) : ItemStack.EMPTY);
        }
        if (ExpeditionKit.hasReward(player, depth)) return new Chest(slots, ItemStack.EMPTY);
        var random = ExpeditionKit.roomRandom(player, seed, 0x597a131efc0e8b7L * (depth + 1L));
        var loot = new ArrayList<ItemStack>();
        String offerKey = "reward_offer_" + depth;
        if (backup.contains(offerKey)) {
            var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var saved = Offer.CODEC.parse(ops, backup.get(offerKey)).result()
                    .orElseThrow(() -> new IllegalStateException("无法读取已保存的奖励选项"));
            saved.items().stream().filter(stack -> !ArsenalItems.retired(stack)).forEach(stack -> loot.add(LegacyRewardItems.upgrade(player, stack)));
            saved.relics().stream().filter(RunRelics.Relic::active).forEach(relic -> loot.add(relicItem(relic)));
        } else {
            loot.addAll(AdventureLoot.roll(player, seed, depth, room));
            addExtras(player, room, depth, loot, random);
        }
        for (int left = coins; left > 0 && loot.size() < CHEST_SIZE; left -= 64)
            loot.add(DungeonCoins.stack(Math.min(left, 64)));
        fill(player, pos, slots, loot, random);
        return new Chest(slots, ItemStack.EMPTY);
    }

    public static SimpleContainer preview(ServerPlayer player, long seed, int depth, String room, BlockPos pos) {
        var random = new SplittableRandom(seed);
        var run = RunRelics.run(player);
        int tier = run == null ? 1 : run.tierAt(depth);
        var loot = new ArrayList<>(AdventureLoot.roll(player, run==null ? 1 : run.stageAt(depth), room, random.split(), random.split(), tier));
        addExtras(player, room, depth, loot, random);
        var slots = new SimpleContainer(CHEST_SIZE);
        fill(player, pos, slots, loot, random);
        return slots;
    }

    private static void addExtras(ServerPlayer player, String room, int depth, List<ItemStack> loot, SplittableRandom random) {
        if (random.nextInt(4) == 0)
            RunRelics.options(player, random.nextLong(), depth, 1).forEach(relic -> loot.add(relicItem(relic)));
        if (KeepsakeDrops.forSource(player, room).chestChance().roll(random))
            loot.add(Research.keepsake(player, room, random.nextLong()));
    }

    private static void fill(ServerPlayer player, BlockPos pos, SimpleContainer slots, List<ItemStack> loot, SplittableRandom random) {
        var level = player.level();
        var context = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.THIS_ENTITY, player).withLuck(player.getLuck()).create(LootContextParamSets.CHEST);
        var supplies = level.getServer().reloadableRegistries().getLootTable(SUPPLIES).getRandomItems(context, random.nextLong());
        var run = RunRelics.run(player);
        for (var stack : supplies) {
            if (run != null && run.rule("scarcity") && ArsenalItems.consumable(stack))
                stack.setCount(Math.max(1, stack.getCount() / 2));
            loot.add(stack);
        }
        var free = new ArrayList<Integer>(CHEST_SIZE);
        for (int i = 0; i < CHEST_SIZE; i++) free.add(i);
        for (var item : loot) {
            if (free.isEmpty()) break;
            slots.setItem(free.remove(random.nextInt(free.size())), item);
        }
    }

    private static ItemStack relicItem(RunRelics.Relic relic) {
        var item = relic.iconStack();
        CustomData.update(DataComponents.CUSTOM_DATA, item,
                data -> data.put(RELIC, RunRelics.Relic.CODEC.encodeStart(NbtOps.INSTANCE, relic).getOrThrow()));
        return item;
    }

    @SubscribeEvent public static void useRelic(PlayerInteractEvent.RightClickItem event) {
        var stack = event.getItemStack();
        var custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null || !custom.contains(RELIC)) return;
        var encoded = custom.copyTag().get(RELIC);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS_SERVER);
        if (event.getEntity() instanceof ServerPlayer player && RunRelics.run(player) != null) {
            RunRelics.Relic.CODEC.parse(NbtOps.INSTANCE, encoded).result().ifPresent(relic -> {
                if (RunRelics.grant(player, relic)) stack.consume(1, player);
            });
        }
    }

    /** The chest, cursor and inventory travel together in one player save. No shared block inventory exists. */
    public static void snapshot(ServerPlayer player, int depth, SimpleContainer slots, ItemStack cursor) {
        var saved = new CompoundTag();
        for (int i = 0; i < slots.getContainerSize(); i++) {
            var stack = slots.getItem(i);
            if (!stack.isEmpty()) saved.put(Integer.toString(i), SavedStacks.save(player, stack));
        }
        if (!cursor.isEmpty()) saved.put("cursor", SavedStacks.save(player, cursor));
        var backup = ExpeditionKit.backup(player);
        if (saved.isEmpty()) backup.remove(chestKey(depth));
        else backup.put(chestKey(depth), saved);
    }

    public static void requireSpace(ServerPlayer player, ItemStack item) {
        var inv = player.getInventory();
        if (inv.getFreeSlot() >= 0) return;
        int space = stackSpace(inv, inv.getItem(Inventory.SLOT_OFFHAND), item);
        for (var stack : inv.getNonEquipmentItems()) space += stackSpace(inv, stack, item);
        if (space < item.getCount()) throw new IllegalStateException("背包空间不足");
    }

    private static int stackSpace(Inventory inv, ItemStack stack, ItemStack reward) {
        return ItemStack.isSameItemSameComponents(stack, reward) ? inv.getMaxStackSize(stack) - stack.getCount() : 0;
    }

    public static void giveItem(ServerPlayer player, ItemStack item) {
        var copy = item.copy();
        player.getInventory().add(copy);
        if (!copy.isEmpty()) throw new IllegalStateException("背包空间不足");
        Codex.discoverGear(player, item);
    }

    public static void markOpened(ServerPlayer player, int depth, Chest chest) {
        snapshot(player, depth, chest.slots(), chest.cursor());
        var backup = ExpeditionKit.backup(player);
        Research.section(backup, "claimed_rooms").putBoolean(Integer.toString(depth), true);
        backup.remove("reward_offer_" + depth);
        ExpeditionKit.savePlayer(player);
    }
}
