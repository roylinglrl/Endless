package dev.endless.world;

import dev.endless.run.DifficultyScaling;

import dev.endless.ui.UiText;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.MobSplitEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;

@EventBusSubscriber(modid = "endless")
public final class DungeonCombat {
    private static final List<String> AFFIXES = List.of("frost","ward","fleet","fury");
    private static final String AFFIX = "endless:elite_trait";
    private static final String EXTRA = "endless:extra_trait";
    private static final String BOSS = "endless.boss";
    private static final String REVIVAL = "endless:revival";
    private static final String SKILL = "endless:boss_skill";
    private static final String NEXT = "endless:next_skill";
    private static final String CAST = "endless:casting";
    private static final String X = "endless:mark_x", Z = "endless:mark_z";

    private DungeonCombat() {}

    @SubscribeEvent public static void split(MobSplitEvent event) {
        if(event.getParent().getPersistentData().contains("endless.enemy")) event.setCanceled(true);
    }

    @SubscribeEvent public static void convert(LivingConversionEvent.Pre event) {
        if(event.getEntity().getPersistentData().contains("endless.enemy")) event.setCanceled(true);
    }

    @SubscribeEvent public static void grief(EntityMobGriefingEvent event) {
        if(event.getEntity()!=null && event.getEntity().getPersistentData().contains("endless.enemy")) event.setCanGrief(false);
    }

    @SubscribeEvent public static void teleport(EntityTeleportEvent.EnderEntity event) {
        var mob=event.getEntity();
        if(!mob.getPersistentData().contains("endless.enemy") || !(mob.level() instanceof ServerLevel level)) return;
        var room=Encounters.of(level).get(mob.getPersistentData().getIntOr("endless.slot", 0),mob.getPersistentData().getIntOr("endless.depth", 0));
        if(room==null) return;
        var center=room.center(); int radius=room.radius()-1;
        boolean forest=room.woodlandRoute() && ForestTrail.forest(room);
        if(Math.abs(event.getTargetX()-center.getX())>radius || Math.abs(event.getTargetZ()-center.getZ())>radius
                || event.getTargetY()<center.getY()+(forest?-4:1) || event.getTargetY()>=center.getY()+(forest?35:RoomBlocks.HEIGHT)) event.setCanceled(true);
    }

    static void configure(ServerLevel level, Encounters.Room room, int index, Mob mob, boolean boss, boolean elite) {
        var state = room.data();
        var tag = mob.getPersistentData();
        var reinforcements=mob.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE);
        if(reinforcements!=null) reinforcements.setBaseValue(0);
        if (boss) tag.putBoolean(BOSS,true);
        if (!state.contains("theme")) return;
        int stage = Math.clamp(state.getIntOr("stage", 0),1,25), rank = state.getIntOr("difficulty", 0);
        var health = mob.getAttribute(Attributes.MAX_HEALTH);
        double scale = 1 + .10*(stage-1) + DifficultyScaling.healthBonus(rank) + .055*(room.partySize()-1);
        if (health != null) {
            health.setBaseValue(Math.min(950,health.getBaseValue()*scale*(boss ? 1.28 : 1)));
            mob.setHealth(mob.getMaxHealth());
        }
        var attack = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack != null) attack.setBaseValue(attack.getBaseValue()*(1+DifficultyScaling.attackBonus(rank)+.045*(stage-1)));
        if (state.getBooleanOr("revival", false) && !boss && Math.floorMod(room.roomSeed()+index,3)==0) tag.putBoolean(REVIVAL,true);
        if (elite) {
            String trait = AFFIXES.get(Math.floorMod(room.roomSeed()+index,AFFIXES.size()));
            tag.putString(AFFIX,trait);
            var name = UiText.literal(traitName(trait));
            if(rank>=9) {
                var extra=AFFIXES.get((AFFIXES.indexOf(trait)+1+Math.floorMod(room.roomSeed()/3,3))%AFFIXES.size());
                tag.putString(EXTRA,extra);
                name.append("·").append(UiText.literal(traitName(extra)));
            }
            mob.setCustomName(name.append(" · ").append(mob.getType().getDescription()));
            mob.setCustomNameVisible(true);
            if (hasTrait(mob,"fleet")) {
                var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
                if (speed != null) speed.setBaseValue(speed.getBaseValue()*1.35);
            }
        }
        if (boss) {
            String skill = state.getBooleanOr("secret_boss", false) ? "eclipse" : state.getStringOr("theme", "");
            if ("snow_mirror".equals(skill)) skill="frost";
            tag.putString(SKILL,skill);
            String name = switch(skill) {
                case "forest" -> "林地守卫";
                case "deep_mine" -> "矿井监工";
                case "cursed_forest" -> "守墓者";
                case "frost" -> "霜窟领主"; case "ember" -> "熔炉暴君";
                case "eclipse" -> state.getBooleanOr("final", false) ? "蚀界君主" : "秘藏守卫"; default -> "遗迹守望者"; };
            mob.setCustomName(UiText.literal(name));
            mob.setCustomNameVisible(true);
            tag.putLong(NEXT,level.getGameTime()+80);
        }
    }

    private static String traitName(String trait) {
        return switch(trait) { case "frost" -> "寒触"; case "ward" -> "盾卫"; case "fleet" -> "疾行"; default -> "狂怒"; };
    }
    private static boolean hasTrait(Mob mob,String trait) {
        var tag=mob.getPersistentData();
        return trait.equals(tag.getStringOr(AFFIX, "")) || trait.equals(tag.getStringOr(EXTRA, ""));
    }

    @SubscribeEvent public static void revive(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !mob.getPersistentData().getBooleanOr(REVIVAL, false)
                || !(mob.level() instanceof ServerLevel level) || level.dimension()!=Arena.DIMENSION) return;
        mob.getPersistentData().remove(REVIVAL);
        mob.getPersistentData().putInt("endless:revivals",1);
        event.setCanceled(true);
        mob.setHealth(Math.max(1,mob.getMaxHealth()*.4f));
        mob.clearFire();
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,mob.getX(),mob.getY()+1,mob.getZ(),20,.3,.4,.3,.1);
    }

    @SubscribeEvent public static void frostHit(LivingDamageEvent.Post event) {
        if (event.getInflictedDamage() > 0 && event.getSource().getEntity() instanceof Mob mob
                && event.getEntity() instanceof ServerPlayer p && p.level().dimension()==Arena.DIMENSION
                && hasTrait(mob,"frost")) {
            p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS,65,0));
        }
    }

    static void tick(ServerLevel level, Encounters.Room room) {
        var players = level.players().stream().filter(p -> p.isAlive() && !p.isSpectator() && !p.isCreative()
                && Arena.inRoom(p,room.slot(),room.depth())).toList();
        long now = level.getGameTime();
        if (room.type().equals("curse")) for (var p : players)
            p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,25,0,false,true));
        for (int i=0;i<room.size();i++) {
            if (!room.alive(i) || !(level.getEntity(room.enemyId(i)) instanceof Mob mob) || !mob.isAlive()) continue;
            var tag = mob.getPersistentData();
            if (hasTrait(mob,"ward") && now%140<10) mob.addEffect(new MobEffectInstance(MobEffects.RESISTANCE,50,0));
            if (hasTrait(mob,"fury") && mob.getHealth()<mob.getMaxHealth()*.5)
                mob.addEffect(new MobEffectInstance(MobEffects.STRENGTH,30,0));
            if (tag.contains(SKILL) && !players.isEmpty()) {
                var nearby = ForestLab.campaign(room) ? players.stream().filter(p -> p.distanceToSqr(mob)<40*40).toList() : players;
                if (!nearby.isEmpty()) bossTick(level,room,mob,nearby,now);
            }
        }
    }

    private static void bossTick(ServerLevel level,Encounters.Room room,Mob mob,List<ServerPlayer> players,long now) {
        var tag = mob.getPersistentData();
        String skill = tag.getStringOr(SKILL, "");
        boolean enraged = mob.getHealth()<=mob.getMaxHealth()*.5f;
        if (enraged && !tag.getBooleanOr("endless:enraged", false)) {
            tag.putBoolean("endless:enraged",true);
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER,mob.getX(),mob.getEyeY(),mob.getZ(),14,.5,.4,.5,.03);
            mob.addEffect(new MobEffectInstance(MobEffects.SPEED,12000,0));
        }
        double radius = (enraged ? 3.4 : 2.6) + (skill.equals("ruins") ? .7 : 0);
        if (tag.contains(CAST)) {
            double x=tag.getDoubleOr(X, 0.0), z=tag.getDoubleOr(Z, 0.0);
            double y=tag.getDoubleOr("endless:cast_y",room.center().getY()+1.0)+.12;
            SimpleParticleType particle = switch(skill) {
                case "frost" -> ParticleTypes.SNOWFLAKE; case "ember" -> ParticleTypes.FLAME;
                case "cursed_forest" -> ParticleTypes.SOUL;
                case "eclipse" -> ParticleTypes.REVERSE_PORTAL; default -> ParticleTypes.CRIT; };
            for(int point=0;point<24;point++) {
                double angle=point*Math.PI/12;
                level.sendParticles(particle,x+Math.cos(angle)*radius,y,z+Math.sin(angle)*radius,2,.05,.05,.05,.01);
            }
            if (now<tag.getLongOr(CAST, 0L)) return;
            for(var p:players) {
                double dx=p.getX()-x, dz=p.getZ()-z;
                if(dx*dx+dz*dz>radius*radius) continue;
                float damage=3+(enraged?2:0)+Math.min(6,room.data().getIntOr("difficulty", 0)/3);
                p.hurt(level.damageSources().mobAttack(mob),damage);
                switch(skill) {
                    case "frost" -> p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS,80,enraged ? 2:1));
                    case "ember" -> p.igniteForSeconds(enraged ? 5:3);
                    case "eclipse" -> {
                        p.addEffect(new MobEffectInstance(MobEffects.DARKNESS,75,0));
                        mob.heal(enraged ? 4:2);
                    }
                    default -> p.knockback(enraged ? 1.5 : 1,-dx,-dz,level.damageSources().mobAttack(mob),damage,true);
                }
            }
            if(tag.getBooleanOr("endless:echo_pending", false)) {
                tag.remove("endless:echo_pending");
                var follow=players.stream().max(Comparator.comparingDouble(p -> p.distanceToSqr(mob))).orElseThrow();
                tag.putDouble("endless:cast_y",follow.getY());tag.putDouble(X,follow.getX());tag.putDouble(Z,follow.getZ());tag.putLong(CAST,now+30);
                return;
            }
            tag.remove(CAST);
            tag.putLong(NEXT,now+(enraged ? 65 : 105));
        } else if (now>=tag.getLongOr(NEXT, 0L)) {
            var target=players.stream().min(Comparator.comparingDouble(p -> p.distanceToSqr(mob))).orElseThrow();
            tag.putDouble("endless:cast_y",target.getY());tag.putDouble(X,target.getX()); tag.putDouble(Z,target.getZ());
            tag.putLong(CAST,now+(enraged ? 30:40));
            tag.putBoolean("endless:echo_pending",room.data().getIntOr("difficulty", 0)>=7 || skill.equals("eclipse") && enraged);
        }
    }
}
