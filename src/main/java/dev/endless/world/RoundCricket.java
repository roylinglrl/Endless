package dev.endless.world;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class RoundCricket extends Monster {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("endless", "round_cricket");
    public static final int BASE_HEALTH = 6, BASE_DAMAGE = 1;
    private static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities("endless");
    private static final DeferredHolder<EntityType<?>, EntityType<RoundCricket>> TYPE = ENTITIES.registerEntityType(
            ID.getPath(), RoundCricket::new, MobCategory.MONSTER,
            builder -> builder.sized(0.85F, 0.92F).eyeHeight(0.61F).updateInterval(1).noLootTable());

    private int nextHop;
    private int lastLanding = -100;
    private int firstAirTick = -100;
    private boolean airborne;

    private RoundCricket(EntityType<? extends RoundCricket> type, Level level) {
        super(type, level);
        xpReward = 1;
    }

    static RoundCricket create(net.minecraft.server.level.ServerLevel level) {
        return TYPE.get().create(level,net.minecraft.world.entity.EntitySpawnReason.EVENT);
    }

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
        bus.addListener(RoundCricket::attributes);
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(TYPE.get(), Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BASE_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.22)
                .add(Attributes.ATTACK_DAMAGE, BASE_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, 14.0).build());
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(1, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, false) {
            @Override protected void checkAndPerformAttack(LivingEntity target) {
                // Keep normal reach, sight and attack cooldown checks during the jump.
                double distance = distanceToSqr(target);
                if (tickCount >= nextHop && isTimeToAttack() && onGround() && !isInWater()
                        && distance > 4 && distance < 12.25 && getSensing().hasLineOfSight(target)) {
                    var direction = target.position().subtract(position()).multiply(1, 0, 1).normalize();
                    setDeltaMovement(direction.x * 0.34, 0.35, direction.z * 0.34);
                    nextHop = tickCount + 32;
                }
                super.checkAndPerformAttack(target);
            }
        });
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide()) {
            boolean flying = !onGround() && !isInWater() && !isPassenger() && isAlive();
            if (flying && !airborne) firstAirTick = tickCount;
            if (!flying && airborne && onGround() && tickCount - firstAirTick > 2) lastLanding = tickCount;
            airborne = flying;
        }
    }

    public float airTicks(float partial) { return airborne ? tickCount - firstAirTick + partial : -1; }
    public float ticksSinceLanding(float partial) { return tickCount - lastLanding + partial; }
}
