package dev.endless.world;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = "endless")
public final class TrainingTargets {
    private static final String INDEX = "endless:training_target";
    private static final String LAST_HIT = "endless:training_last_hit";
    private static final int REST_TICKS = 100;
    private static final float HEALTH = 1024;

    private TrainingTargets() {}

    static void ensure(ServerLevel level, Encounters.Room room) { maintain(level, room, false); }
    static void reset(ServerLevel level, Encounters.Room room) { maintain(level, room, true); }

    static void remove(ServerLevel level, Encounters.Room room) {
        for (int i = 0; i < DamageRange.TARGETS.size(); i++) {
            var target = level.getEntity(room.enemyId(i));
            if (target != null && marked(target)) target.discard();
        }
    }

    private static void maintain(ServerLevel level, Encounters.Room room, boolean reset) {
        for (int i = 0; i < DamageRange.TARGETS.size(); i++) {
            var feet = room.center().offset(DamageRange.TARGETS.get(i));
            if (!level.areEntitiesLoaded(ChunkPos.containing(feet).pack())) continue;
            var anchor = Vec3.atBottomCenterOf(feet);
            var id = room.enemyId(i);
            var existing = level.getEntity(id);
            if (existing == null) {
                var cow = EntityTypes.COW.create(level, EntitySpawnReason.EVENT);
                if (cow == null) continue;
                cow.setUUID(id);
                cow.getPersistentData().putInt(INDEX, i);
                cow.setCustomName(Component.translatable(i == 0 ? "endless.admin.target_melee" : "endless.admin.target_ranged"));
                cow.setNoAi(true);
                cow.setNoGravity(true);
                cow.setPersistenceRequired();
                cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
                cow.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                cow.getAttribute(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE).setBaseValue(1);
                cow.setHealth(cow.getMaxHealth());
                cow.snapTo(feet, 180, 0);
                cow.setYHeadRot(180);
                cow.setYBodyRot(180);
                level.addFreshEntity(cow);
            } else if (existing instanceof Cow cow && marked(cow)) {
                if (cow.distanceToSqr(anchor) > 0.001) cow.snapTo(feet, 180, 0);
                cow.setDeltaMovement(Vec3.ZERO);
                var data = cow.getPersistentData();
                if (reset || data.contains(LAST_HIT) && level.getGameTime() - data.getLongOr(LAST_HIT, 0L) >= REST_TICKS) {
                    cow.removeAllEffects();
                    cow.clearFire();
                    cow.setTicksFrozen(0);
                    cow.setArrowCount(0);
                    cow.setStingerCount(0);
                    cow.setAbsorptionAmount(0);
                    cow.setHealth(cow.getMaxHealth());
                    cow.damageCooldownTime = 0;
                    cow.hurtTime = 0;
                    data.remove(LAST_HIT);
                }
            }
        }
    }

    private static boolean marked(Entity entity) {
        return entity instanceof Cow && entity.getPersistentData().contains(INDEX);
    }

    private static Encounters.Room roomOf(ServerLevel level, Entity entity) {
        if (level.dimension() != RoomLab.DIMENSION || !marked(entity)) return null;
        var room = Encounters.of(level).at(entity.blockPosition());
        int index = entity.getPersistentData().getIntOr(INDEX, -1);
        return room != null && DamageRange.TYPE.equals(room.type()) && index >= 0 && index < DamageRange.TARGETS.size()
                && room.enemyId(index).equals(entity.getUUID()) ? room : null;
    }

    public static boolean ownedBy(ServerPlayer player, Entity target) {
        if (!marked(target) || target.level() != player.level()) return false;
        var room = roomOf(player.level(), target);
        return room != null && owns(player, room);
    }

    private static boolean owns(ServerPlayer player, Encounters.Room room) {
        return player.isAlive() && !player.isSpectator() && RoomLab.damageRange(player) == room;
    }

    private static boolean permitted(ServerLevel level, Entity target, Entity source) {
        var room = roomOf(level, target);
        if (room == null) return false;
        if (source instanceof TraceableEntity projectile) source = projectile.getOwner();
        if (source instanceof ServerPlayer player) return player.level() == level && owns(player, room);
        if (source != null) return false;
        // Fire ticks and poison no longer carry the original shooter's identity.
        return room.data().read(RoomLab.OWNER, UUIDUtil.CODEC).map(level.getServer().getPlayerList()::getPlayer)
                .filter(owner -> owner.level() == level && owns(owner, room)).isPresent();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void incoming(LivingIncomingDamageEvent event) {
        var target = event.getEntity();
        if (!marked(target) || !(target.level() instanceof ServerLevel level)) return;
        var source = event.getSource();
        var attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
        if (!permitted(level, target, attacker)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void effect(MobEffectEvent.Applicable event) {
        var target = event.getEntity();
        if (marked(target) && target.level() instanceof ServerLevel level && !permitted(level, target, event.getEffectSource()))
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
    }

    @SubscribeEvent
    public static void applied(MobEffectEvent.Added event) {
        var target = event.getEntity();
        if (marked(target) && target.level() instanceof ServerLevel level)
            target.getPersistentData().putLong(LAST_HIT, level.getGameTime());
    }

    @SubscribeEvent
    public static void damaged(LivingDamageEvent.Post event) {
        var target = event.getEntity();
        if (!marked(target) || !(target.level() instanceof ServerLevel level)) return;
        var room = roomOf(level, target);
        float damage = event.getHealthDamage() + event.getReduction(DamageContainer.Reduction.ABSORPTION);
        if (room != null && damage > 0 && Float.isFinite(damage)) {
            target.getPersistentData().putLong(LAST_HIT, level.getGameTime());
            DamageRangeStats.record(level, room, damage);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void lethal(LivingDeathEvent event) {
        var target = event.getEntity();
        if (marked(target) && target.level() instanceof ServerLevel) {
            event.setCanceled(true);
            target.setHealth(target.getMaxHealth());
        }
    }

    @SubscribeEvent
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        // Leave the item-use fallback available for staves and other right-click weapons.
        if (marked(event.getTarget())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.PASS);
        }
    }

    @SubscribeEvent
    public static void loaded(EntityJoinLevelEvent event) {
        if (marked(event.getEntity()) && event.getLevel() instanceof ServerLevel level
                && roomOf(level, event.getEntity()) == null) event.setCanceled(true);
    }
}
