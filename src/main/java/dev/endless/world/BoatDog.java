package dev.endless.world;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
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

public final class BoatDog extends Monster {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("endless", "boat_dog");
    public static final int BASE_HEALTH = 14, BASE_DAMAGE = 3;
    private static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities("endless");
    private static final DeferredHolder<EntityType<?>, EntityType<BoatDog>> TYPE = ENTITIES.registerEntityType(
            ID.getPath(), BoatDog::new, MobCategory.MONSTER,
            builder -> builder.sized(1.12F, 1.12F).eyeHeight(0.84F).updateInterval(1).noLootTable());

    private BoatDog(EntityType<? extends BoatDog> type, Level level) {
        super(type, level);
        xpReward = 1;
    }

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
        bus.addListener(BoatDog::attributes);
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(TYPE.get(), Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BASE_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.ATTACK_DAMAGE, BASE_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, 14.0).build());
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(1, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.12, true) {
            @Override protected int getAttackInterval() { return 14; }
        });
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.72));
        goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }
}
