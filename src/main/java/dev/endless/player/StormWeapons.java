package dev.endless.player;

import java.util.Set;
import java.util.function.BiFunction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

@EventBusSubscriber(modid="endless")
public final class StormWeapons {
    static final int COLOR=0x9caaff;
    static final Set<String> STATS=Set.of("arc_gap","arc_tail","afterglow","first_contact","capacity","conduction",
            "dynamo","backflow","split_wire","shock_flat","shock_percent");
    static final String SHOT="endless:electric_shot";
    private StormWeapons() {}
    public static boolean electricAffix(String id) { return STATS.contains(id) || id.equals("stormforge") || id.equals("rift_shot"); }
    static boolean charm(ItemStack s) { return s.is(ArsenalItems.SPARK_HEART.get()) || s.is(ArsenalItems.CURRENT_SHIELD.get()) || s.is(ArsenalItems.PHASE_CONVERTER.get()); }
    static boolean single(String id) { return switch(id) {
        case "first_contact","backflow","dynamo","afterglow","split_wire","stormforge","rift_shot" -> true;
        default -> false;
    }; }
    static boolean flag(String id) { return switch(id) {
        case "afterglow","split_wire","stormforge","rift_shot" -> true;
        default -> false;
    }; }
    static boolean unique(ItemStack s) { return charm(s) || s.is(ArsenalItems.THUNDER_HAMMER.get()); }
    static boolean themed(ItemStack s) { return s.is(ArsenalItems.THUNDERSPINE.get()) || s.is(ArsenalItems.STORM_PIKE.get()) || s.is(ArsenalItems.THUNDER_HAMMER.get()); }
    private static boolean forged(ItemStack s) {
        return !ExpeditionKit.isStartingItem(s) && (s.is(ArsenalItems.THUNDER_HAMMER.get()) || s.is(ArsenalItems.STORM_PIKE.get()) || RolledGear.stat(s,"stormforge")>0);
    }
    private static String counter(ServerPlayer p,ItemStack s) {
        return "endless:stroke/"+p.getInventory().getSelectedSlot()+"/"+BuiltInRegistries.ITEM.getKey(s.getItem());
    }
    public static void punch(ServerPlayer p) {
        var weapon=p.getMainHandItem();
        if (!p.isSpectator() && forged(weapon)) {
            var key=counter(p,weapon);
            p.getPersistentData().putInt(key,(p.getPersistentData().getIntOr(key,0)+1)%3);
        }
    }
    public static boolean melee(ServerPlayer p,ItemStack weapon,Entity target,DamageSource physical,float damage,double scale,
                                BiFunction<DamageSource,Float,Boolean> hit) {
        if (!(target instanceof LivingEntity victim)) return hit.apply(physical,damage);
        if (forged(weapon) && p.getPersistentData().getIntOr(counter(p,weapon),0)==2) {
            var stats=ChainLightning.snapshot(p,weapon);
            return ChainLightning.cast(p,victim,p,damage,stats,0,hit);
        }
        boolean landed=hit.apply(physical,damage);
        if (landed) {
            var stats=ChainLightning.snapshot(p,weapon);
            double flat=ChainLightning.stat(stats,"shock_flat")*scale*(1+ChainLightning.stat(stats,"shock_percent")/100);
            boolean hammer=weapon.is(ArsenalItems.THUNDER_HAMMER.get());
            if (flat>0) ChainLightning.secondary(p,victim,flat*(hammer && victim.hasEffect(StormState.PARALYSIS)?1.2:1));
            if (hammer) StormState.paralyze(p,victim,1);
        }
        return landed;
    }
    @SubscribeEvent public static void arrowFired(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow) || event.loadedFromDisk() || !(arrow.getOwner() instanceof ServerPlayer p)) return;
        var weapon=arrow.getWeaponItem();
        if (weapon==null || !(weapon.getItem() instanceof ProjectileWeaponItem)) return;
        boolean rift=!ExpeditionKit.isStartingItem(weapon) && (weapon.is(ArsenalItems.RIFT_BOW.get()) || RolledGear.stat(weapon,"rift_shot")>0);
        boolean bow=weapon.getItem() instanceof BowItem;
        int held=p.getTicksUsingItem();
        var stats=ChainLightning.snapshot(p,weapon);
        boolean charged=rift && (bow ? held>=BowItem.MAX_DRAW_DURATION : weapon.getItem() instanceof CrossbowItem);
        if (!charged && ChainLightning.stat(stats,"shock_flat")==0) return;
        stats.putBoolean("charged",charged);
        stats.putBoolean("perfect",charged && bow && held<=BowItem.MAX_DRAW_DURATION+10);
        arrow.getPersistentData().put(SHOT,stats);
    }
    public static boolean arrow(AbstractArrow arrow,Entity target,DamageSource original,float damage,
                                BiFunction<DamageSource,Float,Boolean> hit) {
        if (!(target instanceof LivingEntity victim) || !(arrow.getOwner() instanceof ServerPlayer p) || !arrow.getPersistentData().contains(SHOT))
            return hit.apply(original,damage);
        var stats=arrow.getPersistentData().getCompoundOrEmpty(SHOT);
        if (stats.getBooleanOr("charged",false))
            return ChainLightning.cast(p,victim,arrow,damage,stats,stats.getBooleanOr("perfect",false)?1:0,hit);
        boolean landed=hit.apply(original,damage);
        if (landed) ChainLightning.secondary(p,victim,ChainLightning.stat(stats,"shock_flat")*(1+ChainLightning.stat(stats,"shock_percent")/100));
        return landed;
    }
    static InteractionResult useBlade(ServerPlayer p) {
        var weapon=p.getMainHandItem();
        var run=RunRelics.run(p);
        if (p.isSpectator() || (run!=null && (!Arcana.inRun(p) || run.mode().equals("weapon") && !ArsenalItems.family(weapon).equals(run.weaponFamily())))) return InteractionResult.PASS;
        if (p.getCooldowns().isOnCooldown(weapon)) return InteractionResult.FAIL;
        if (!ReturningBladeProjectile.launch(p,weapon)) return InteractionResult.FAIL;
        if (!p.hasInfiniteMaterials()) weapon.shrink(1);
        return InteractionResult.SUCCESS_SERVER;
    }
    @SubscribeEvent public static void arrowTrail(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event) {
        if (event.getEntity() instanceof AbstractArrow arrow && arrow.level() instanceof net.minecraft.server.level.ServerLevel level
                && arrow.tickCount%2==0 && arrow.getDeltaMovement().lengthSqr()>.001
                && arrow.getPersistentData().getCompoundOrEmpty(SHOT).getBooleanOr("charged",false))
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,arrow.getX(),arrow.getY(),arrow.getZ(),2,.04,.04,.04,.01);
    }
}
