package dev.endless.player;

import dev.endless.run.RunStore;
import dev.endless.world.Arena;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.core.particles.ParticleTypes;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

@EventBusSubscriber(modid = "endless")
public final class RelicEffects {
    private static final Set<UUID> conducting = new HashSet<>();

    static RunStore.Run encounter(ServerPlayer player, Mob enemy) {
        if (player.level() != enemy.level() || !player.level().dimension().equals(Arena.DIMENSION)
                || player.isSpectator() || !player.isAlive()) return null;
        var run = RunRelics.run(player);
        return run != null && belongs(enemy, run) && Arena.inRoom(player, run.slot(), run.depth()) ? run : null;
    }

    static boolean belongs(Mob mob, RunStore.Run run) {
        var data = mob.getPersistentData();
        return data.contains("endless.slot") && data.getIntOr("endless.slot", 0) == run.slot()
                && data.contains("endless.depth") && data.getIntOr("endless.depth", 0) == run.depth()
                && data.contains("endless.enemy") && data.getIntOr("endless.enemy", 0) >= 0;
    }

    @SubscribeEvent public static void outgoing(LivingIncomingDamageEvent event) {
        var source = event.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player) || !(event.getEntity() instanceof Mob target)
                || source.is(DamageTypes.THORNS)) return;
        var run = encounter(player, target);
        if (run == null) return;
        boolean direct=source.is(DamageTypes.PLAYER_ATTACK);
        if (direct && !net.neoforged.fml.ModList.get().isLoaded("combat_overhaul") && ArsenalItems.family(player.getMainHandItem()).equals("axe"))
            event.addReductionModifier(DamageContainer.Reduction.ARMOR,(container,reduction)->reduction * .5f);
    }

    @SubscribeEvent public static void landed(LivingDamageEvent.Post event) {
        if (event.getHealthDamage()<=0 || !(event.getSource().getEntity() instanceof ServerPlayer p) || !(event.getEntity() instanceof Mob enemy)) return;
        var run=encounter(p,enemy);
        if(run==null) return;
        if(event.getSource().is(DamageTypes.LIGHTNING_BOLT) && conducting.add(p.getUUID())) {
            try { chain(p,enemy,run); } finally { conducting.remove(p.getUUID()); }
        }
        if(event.getSource().is(DamageTypes.PLAYER_ATTACK) && !net.neoforged.fml.ModList.get().isLoaded("combat_overhaul") && ArsenalItems.family(p.getMainHandItem()).equals("hammer"))
            enemy.addEffect(new MobEffectInstance(MobEffects.SLOWNESS,26,5),p);
    }

    private static void chain(ServerPlayer p,Mob target,RunStore.Run run) {
        for(var relic:RunRelics.owned(p)) if(relic.definition().effect() instanceof RunRelics.Aura aura && aura.kind()==RunRelics.Kind.STORM) {
            var hit=target.level().getEntitiesOfClass(Mob.class,target.getBoundingBox().inflate(aura.radius()),
                    mob->mob!=target && mob.isAlive() && belongs(mob,run) && mob.distanceTo(target)<=aura.radius());
            hit.stream().sorted(java.util.Comparator.comparingDouble(mob->mob.distanceToSqr(target))).limit(3).forEach(mob->{
                mob.hurtServer(p.level(),p.damageSources().source(DamageTypes.LIGHTNING_BOLT,p,p),(float)(aura.power()*RunRelics.multiplier(p,relic)));
                p.level().sendParticles(ParticleTypes.ELECTRIC_SPARK,mob.getX(),mob.getEyeY(),mob.getZ(),12,.3,.4,.3,.04);
            });
        }
    }

}
