package dev.endless.player;

import java.util.Collections;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Only called for newly produced items. Existing inventories, dropped stacks and saved offers are never enrolled. */
@EventBusSubscriber(modid = "endless")
public final class NaturalGemSockets {
    private static final String CRAFTED = "endless:socket_crafts";
    private static final Set<Mob> newlySpawned = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private NaturalGemSockets() {}

    /** The caller owns the freshly created stack, including when it is a merchant's new offer template. */
    public static void create(ItemStack stack, ServerLevel level, LongSupplier seed) {
        if (stack.isEmpty() || stack.getMaxStackSize() != 1 || RolledGear.isRolled(stack)) return;
        var custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom != null && custom.contains(GemSockets.NATURAL)) return;
        String group = RolledGear.profileGroup(level.getServer(), stack);
        if (group.isEmpty() && (stack.is(ItemTags.SPEARS) || stack.is(Items.TRIDENT))) group = "melee";
        if (!GemSockets.eligible(stack, group)) return;
        var slot = switch (group) {
            case "armor" -> RolledGear.armorSlot(stack);
            case "shield" -> EquipmentSlot.OFFHAND;
            default -> EquipmentSlot.MAINHAND;
        };
        if (slot == null) return;
        var data = new CompoundTag();
        data.putInt("tier", 1);
        data.putString("group", group);
        data.putString("slot", slot.getName());
        GemSockets.initialize(data, GemRules.rollCount(level.getServer(), new SplittableRandom(seed.getAsLong())));
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(GemSockets.NATURAL, data));
    }

    public static void craftingPreview(ServerPlayer player, ItemStack result) {
        // Moving ingredients or reopening a crafting screen cannot fish for a better preview.
        create(result, player.level(), () -> {
            var persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
            long counter = persistent.getLongOr(CRAFTED, 0L);
            return player.level().getSeed() ^ player.getUUID().getLeastSignificantBits() ^ player.getUUID().getMostSignificantBits()
                    ^ counter * 0xb5556878643ed1eL ^ BuiltInRegistries.ITEM.getKey(result.getItem()).hashCode();
        });
    }

    @SubscribeEvent public static void crafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var custom = event.getCrafting().get(DataComponents.CUSTOM_DATA);
        if (custom == null || !custom.contains(GemSockets.NATURAL)) return;
        var persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        persistent.putLong(CRAFTED, persistent.getLongOr(CRAFTED, 0L) + 1);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persistent);
    }

    @SubscribeEvent public static void spawning(FinalizeSpawnEvent event) {
        switch (event.getSpawnType()) {
            case NATURAL, CHUNK_GENERATION, SPAWNER, STRUCTURE, REINFORCEMENT, PATROL, TRIAL_SPAWNER, SPAWN_ITEM_USE ->
                    newlySpawned.add(event.getEntity());
        }
    }

    @SubscribeEvent public static void spawned(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(event.getLevel() instanceof ServerLevel level)
                || !newlySpawned.remove(mob) || event.loadedFromDisk()) return;
        for (var slot : EquipmentSlot.values()) create(mob.getItemBySlot(slot), level, mob.getRandom()::nextLong);
    }
}
