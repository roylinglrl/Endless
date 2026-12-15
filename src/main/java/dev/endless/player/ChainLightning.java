package dev.endless.player;

import dev.endless.mixin.DamageCooldownAccess;
import dev.endless.world.TrainingTargets;
import java.util.*;
import java.util.function.BiFunction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid="endless")
public final class ChainLightning {
    static final ResourceKey<DamageType> HIT = ResourceKey.create(Registries.DAMAGE_TYPE,Identifier.parse("endless:chain_lightning"));
    static final ResourceKey<DamageType> ARC = ResourceKey.create(Registries.DAMAGE_TYPE,Identifier.parse("endless:conducted_lightning"));
    private static final String SPARK="endless:ground_spark";
    private ChainLightning() {}

    static boolean enemy(ServerPlayer p, LivingEntity e) {
        if (e==p || !e.isAlive() || p.isAlliedTo(e)) return false;
        if (RunRelics.run(p)!=null) return e instanceof Mob m && Arcana.canTarget(p,m);
        return e instanceof Enemy || e instanceof Mob m && (TrainingTargets.ownedBy(p,m) || m.getTarget()==p);
    }

    // Store only scalar inputs. Projectiles and ground sparks can outlive a slot change.
    static CompoundTag snapshot(ServerPlayer p, ItemStack weapon) {
        var tag=new CompoundTag();
        collectStats(tag,GemSockets.data(weapon));
        for (var slot : GearCombat.DEFENSIVE_SLOTS) {
            var roll=GemSockets.data(p.getItemBySlot(slot));
            if (roll!=null && slot.getName().equals(roll.getStringOr("slot",""))) collectStats(tag,roll);
        }
        tag.putBoolean("hammer",weapon.is(ArsenalItems.THUNDER_HAMMER.get()));
        return tag;
    }
    private static void collectStats(CompoundTag target,CompoundTag roll) {
        if (roll==null) return;
        var stats=roll.getCompoundOrEmpty("stats");
        for (String id:StormWeapons.STATS) {
            double value=stat(stats,id)+GemSockets.bonus(roll,id);
            if (value<=0) continue;
            double old=stat(target,id);
            target.putDouble(id,StormWeapons.single(id)?Math.max(value,old):value+old);
        }
    }
    static double stat(CompoundTag t,String key) { return t.getDoubleOr(key,0d); }

    private static final class Path {
        LivingEntity last;
        final Map<Integer,Integer> visits=new HashMap<>();
        boolean stopped;
        Path(LivingEntity primary) { visit(primary); }
        void visit(LivingEntity target) { last=target; visits.merge(target.getId(),1,Integer::sum); }
    }

    static boolean cast(ServerPlayer p, LivingEntity first, Entity direct, double converted, CompoundTag stats,
                        int bonus, BiFunction<DamageSource,Float,Boolean> primary) {
        double base=(converted+stat(stats,"shock_flat"))*(1+stat(stats,"shock_percent")/100);
        return resolve(p,first,direct,base,stats,bonus,primary,true,0);
    }
    static boolean castSpell(ServerPlayer p,LivingEntity target,double damage,CompoundTag stats,int chargeCost) {
        double base=(damage+stat(stats,"shock_flat"))*(1+stat(stats,"shock_percent")/100);
        return resolve(p,target,p,base,stats,0,(source,amount)->target.hurtServer(p.level(),source,amount),true,chargeCost);
    }
    private static boolean resolve(ServerPlayer p, LivingEntity first, Entity direct, double base, CompoundTag stats,
                                   int bonus, BiFunction<DamageSource,Float,Boolean> primary, boolean makeSpark,int chargeCost) {
        if (base<=0 || p.isAlliedTo(first) || first==p) return false;
        int charge=StormState.charge(p);
        boolean overload=charge==10;
        double reduction=(20-stat(stats,"conduction")-(p.getOffhandItem().is(ArsenalItems.PHASE_CONVERTER.get())?charge:0))/100;
        double decay=Math.max(.05,overload?reduction*.5:reduction);
        int jumps=2+bonus+(int)Math.round(stat(stats,"capacity"))+(overload?2:0);
        double radius=4+stat(stats,"arc_gap");
        boolean split=stat(stats,"split_wire")>0;
        var source=p.damageSources().source(HIT,direct,p);
        boolean fresh=first.getHealth()>first.getMaxHealth()*.85;
        if (!primary.apply(source,(float)(base*targetFactor(first,stats,fresh)))) return false;
        if (overload || chargeCost>0) StormState.spend(p,overload?10:chargeCost);
        var contact=first.getBoundingBox().getCenter();
        p.level().sendParticles(ParticleTypes.ELECTRIC_SPARK,contact.x,contact.y,contact.z,8,.15,.18,.15,.04);
        StormState.combat(p);
        onHit(p,first,stats,fresh);
        var paths=split ? List.of(new Path(first),new Path(first)) : List.of(new Path(first));
        var last=first;
        int missing=0;
        double energy=split?.5:1;
        for (int jump=1;jump<=jumps;jump++) {
            LivingEntity sibling=null;
            for (var path : paths) {
                if (path.stopped) continue;
                LivingEntity next=next(p,path,stats,radius,sibling);
                if (next==p) {
                    arc(p,path.last,p);
                    path.visit(p);
                    p.getPersistentData().putLong("endless:dynamo_ready",p.level().getGameTime()+120);
                    StormState.shield(p,"dynamo",stat(stats,"dynamo")/100,80);
                    p.addEffect(new MobEffectInstance(MobEffects.SPEED,80,0),p);
                    StormState.gain(p,2);
                    next=next(p,path,stats,radius,sibling);
                }
                if (next==null) { missing+=jumps-jump+1; path.stopped=true; continue; }
                double repeat=path.visits.containsKey(next.getId())?stat(stats,"backflow")/100:1;
                double amount=base*Math.max(.1,1-jump*decay)*energy*repeat;
                boolean high=next.getHealth()>next.getMaxHealth()*.85;
                arc(p,path.last,next);
                if (!secondary(p,next,amount*targetFactor(next,stats,high))) {
                    missing+=jumps-jump+1; path.stopped=true; continue;
                }
                onHit(p,next,stats,high);
                path.visit(next); sibling=next; last=next;
            }
            if (paths.stream().allMatch(path -> path.stopped)) break;
        }
        if (missing>0) {
            if (stat(stats,"arc_tail")>0) secondary(p,first,base*missing*energy*stat(stats,"arc_tail")/100);
            else if (stat(stats,"afterglow")>0) StormState.gain(p,missing);
        }
        if (overload) {
            Vec3 center=last.position();
            p.level().sendParticles(ParticleTypes.ELECTRIC_SPARK,center.x,last.getY()+.5,center.z,36,.85,.3,.85,.08);
            for (var e:p.level().getEntitiesOfClass(LivingEntity.class,new AABB(center,center).inflate(2),
                    e -> e.distanceToSqr(center)<=4 && (e==first || enemy(p,e)))) {
                if (secondary(p,e,.6*base)) StormState.paralyze(p,e,2);
            }
        }
        if (makeSpark && p.getOffhandItem().is(ArsenalItems.SPARK_HEART.get())) spark(p,last,base,stats);
        return true;
    }
    private static LivingEntity next(ServerPlayer p,Path path,CompoundTag stats,double radius,LivingEntity sibling) {
        var from=path.last;
        var candidates=p.level().getEntitiesOfClass(LivingEntity.class,from.getBoundingBox().inflate(radius),e -> {
            if (e==from || e.distanceToSqr(from)>radius*radius) return false;
            return enemy(p,e) && path.visits.getOrDefault(e.getId(),0)<(stat(stats,"backflow")>0?2:1);
        });
        if (stat(stats,"dynamo")>0 && from!=p && from.distanceToSqr(p)<=radius*radius
                && !path.visits.containsKey(p.getId()) && p.isAlive()
                && p.getPersistentData().getLongOr("endless:dynamo_ready",0L)<=p.level().getGameTime()) candidates.add(p);
        if (sibling!=null && candidates.size()>1) candidates.remove(sibling);
        return preferred(from.position(),candidates);
    }
    static LivingEntity preferred(Vec3 from,List<LivingEntity> candidates) {
        double min=candidates.stream().mapToDouble(e->e.distanceToSqr(from)).min().orElse(Double.POSITIVE_INFINITY);
        double limit=Math.pow(Math.sqrt(min)+1,2);
        return candidates.stream().filter(e->e.distanceToSqr(from)<=limit)
                .min(Comparator.<LivingEntity,Boolean>comparing(e->!e.hasEffect(StormState.PARALYSIS))
                        .thenComparingDouble(e->e.distanceToSqr(from)).thenComparingInt(Entity::getId)).orElse(null);
    }
    private static double targetFactor(LivingEntity target,CompoundTag stats,boolean high) {
        double factor=high?1+stat(stats,"first_contact")/100:1;
        return stats.getBooleanOr("hammer",false) && target.hasEffect(StormState.PARALYSIS)?factor*1.2:factor;
    }
    private static void onHit(ServerPlayer p,LivingEntity target,CompoundTag stats,boolean high) {
        int n=(high && stat(stats,"first_contact")>0?1:0)+(stats.getBooleanOr("hammer",false)?1:0);
        if(n>0) StormState.paralyze(p,target,n);
    }
    static boolean secondary(ServerPlayer p,LivingEntity target,double damage) {
        if (damage<=0 || !target.isAlive()) return false;
        int old=target.getInvulnerableTime();
        var access=(DamageCooldownAccess)target;
        float last=access.endless$getLastHurt();
        try { return target.hurtServer(p.level(),p.damageSources().source(ARC,p,p),(float)damage); }
        finally { target.setInvulnerableTime(old); access.endless$setLastHurt(last); }
    }
    private static void arc(ServerPlayer p,Entity from,Entity to) {
        Vec3 a=from.getBoundingBox().getCenter(), delta=to.getBoundingBox().getCenter().subtract(a);
        int steps=Math.clamp((int)Math.ceil(delta.length()*4),1,40);
        for (int i=1;i<=steps;i++) {
            Vec3 v=a.add(delta.scale((double)i/steps));
            p.level().sendParticles(ParticleTypes.ELECTRIC_SPARK,v.x,v.y,v.z,1,.045,.045,.045,.005);
        }
    }
    private static void spark(ServerPlayer p,LivingEntity last,double base,CompoundTag stats) {
        var level=p.level();
        var cloud=new AreaEffectCloud(level,last.getX(),last.getY()+.15,last.getZ());
        cloud.setCustomParticle(ParticleTypes.ELECTRIC_SPARK); cloud.setRadius(.4f); cloud.setDuration(200); cloud.setWaitTime(0);
        var data=cloud.getPersistentData();
        data.put(SPARK,stats.copy()); data.putDouble("endless:spark_base",base*.35);
        data.putLong("endless:spark_time",level.getGameTime());
        level.addFreshEntity(cloud);
    }
    @SubscribeEvent public static void limitSparks(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof AreaEffectCloud cloud) || !(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)
                || !cloud.getPersistentData().contains(SPARK)) return;
        long birth=cloud.getPersistentData().getLongOr("endless:spark_time",0L);
        if (level.getGameTime()-birth>=200) { event.setCanceled(true); return; }
        var existing=level.getEntities(EntityTypes.AREA_EFFECT_CLOUD,e->e.isAlive() && e.getPersistentData().contains(SPARK));
        if (existing.size()<10) return;
        var oldest=existing.stream().min(Comparator.comparingLong((AreaEffectCloud e)->e.getPersistentData().getLongOr("endless:spark_time",0L))
                .thenComparingInt(Entity::getId)).orElseThrow();
        if (birth<oldest.getPersistentData().getLongOr("endless:spark_time",0L)) event.setCanceled(true);
        else oldest.discard();
    }
    @SubscribeEvent public static void pickup(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof AreaEffectCloud c) || !(c.level() instanceof net.minecraft.server.level.ServerLevel level)
                || !c.getPersistentData().contains(SPARK)) return;
        var data=c.getPersistentData();
        if (level.getGameTime()-data.getLongOr("endless:spark_time",0L)>=200) { c.discard(); return; }
        if (c.tickCount%4==0) level.sendParticles(ParticleTypes.ELECTRIC_SPARK,c.getX(),c.getY()+.2,c.getZ(),2,.13,.10,.13,.01);
        var p=level.players().stream().filter(e->e.isAlive() && !e.isSpectator() && e.distanceToSqr(c)<1.5)
                .min(Comparator.comparingDouble(e->e.distanceToSqr(c))).orElse(null);
        if (p==null) return;
        c.discard(); StormState.gain(p,2);
        var stats=data.getCompoundOrEmpty(SPARK);
        double r=4+stat(stats,"arc_gap");
        var first=preferred(c.position(),level.getEntitiesOfClass(LivingEntity.class,c.getBoundingBox().inflate(r),
                e->enemy(p,e) && e.distanceToSqr(c)<=r*r));
        if (first!=null) {
            arc(p,c,first);
            resolve(p,first,p,stat(data,"endless:spark_base"),stats,0,(source,amount)->secondary(p,first,amount),false,0);
        }
    }
}
