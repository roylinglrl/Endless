package dev.endless.player;

import dev.endless.ui.UiText;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.world.Arena;
import dev.endless.world.RoomLab;
import dev.endless.world.TrainingTargets;
import net.minecraft.nbt.CompoundTag;
import java.util.Map;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class Arcana {
    public static final int CANNON_COOLDOWN = 48;
    record Spell(String kind, String name, int cost, int cooldown, float range, float power) {
        static final Codec<Spell> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("kind").forGetter(Spell::kind), Codec.STRING.fieldOf("name").forGetter(Spell::name),
                Codec.intRange(0,Mana.MAX).fieldOf("cost").forGetter(Spell::cost), Codec.intRange(0,1200).fieldOf("cooldown").forGetter(Spell::cooldown),
                Codec.floatRange(1,64).fieldOf("range").forGetter(Spell::range), Codec.floatRange(0,100).fieldOf("power").forGetter(Spell::power)
        ).apply(i, Spell::new));
    }
    private static final DataCatalog<Spell,Map<Identifier,Spell>> SPELLS = new DataCatalog<>("spells", Spell.CODEC, Map::copyOf);
    static Spell definition(ServerPlayer player, StaffSpells.Skill skill) {
        return SPELLS.get(player).get(skill.id);
    }
    @SubscribeEvent public static void register(AddServerReloadListenersEvent e) { SPELLS.register(e); }
    private Arcana() {}

    static Map<Identifier, Component> scrollDescriptions(ServerPlayer player) {
        var descriptions = new java.util.HashMap<Identifier, Component>();
        SPELLS.get(player).forEach((id, spell) -> {
            var key = id.getNamespace().equals("endless") ? "endless.spell." + id.getPath() : id.toLanguageKey("spell");
            var name = UiText.data(key, spell.name());
            descriptions.put(id, Component.translatable("endless.item_use.spell_stats", name, spell.cost(), spell.cooldown()/20.0));
        });
        return descriptions;
    }

    static boolean inRun(ServerPlayer p) {
        return RunRelics.run(p) != null && p.isAlive() && !p.isSpectator() && p.level().dimension().equals(Arena.DIMENSION)
                && ExpeditionKit.hasKit(p);
    }
    static boolean canPractice(ServerPlayer player) {
        return (player.hasInfiniteMaterials() || RoomLab.inDamageRange(player)) && player.isAlive() && !player.isSpectator()
                && !player.level().dimension().equals(Arena.DIMENSION) && RunRelics.run(player) == null;
    }

    static CompoundTag spellState(ServerPlayer player, boolean practice) {
        if (!practice) return ExpeditionKit.backup(player);
        var data = player.getPersistentData();
        var state = data.getCompound("endless:creative_spellbook");
        if (state.isPresent()) return state.get();
        var book = new CompoundTag();
        data.put("endless:creative_spellbook", book);
        return book;
    }

    static InteractionResult useWeapon(ServerPlayer p, InteractionHand hand, String name) {
        var weapon = p.getItemInHand(hand);
        boolean practice = canPractice(p);
        if (hand != InteractionHand.MAIN_HAND || (!practice && !inRun(p))) return InteractionResult.PASS;
        if (p.getCooldowns().isOnCooldown(weapon)) return InteractionResult.FAIL;
        var run = RunRelics.run(p);
        if (run != null && run.mode().equals("weapon") && !ArsenalItems.family(weapon).equals(run.weaponFamily())) return InteractionResult.FAIL;
        if (name.equals("returning_blade")) {
            if (!ReturningBladeProjectile.launch(p, weapon)) return InteractionResult.FAIL;
        } else if (name.equals("hand_cannon")) {
            p.getCooldowns().addCooldown(weapon,CANNON_COOLDOWN);
            var target = target(p,32);
            var source = p.damageSources().source(DamageTypes.MOB_PROJECTILE,p,p);
            if (target!=null) target.hurtServer(p.level(),source,weaponDamage(weapon,12,GemAttackDamage.weaponAndArmor(weapon,p)));
            trail(p, target,32,ParticleTypes.CRIT);
            var muzzle = emissionPoint(p);
            p.level().sendParticles(ParticleTypes.SMALL_FLAME,muzzle.x,muzzle.y,muzzle.z,3,.035,.035,.035,.012);
            p.level().playSound(null,p.blockPosition(),SoundEvents.FIREWORK_ROCKET_BLAST,SoundSource.PLAYERS,0.6f,0.72f);
        } else return InteractionResult.PASS;
        return name.equals("hand_cannon") ? InteractionResult.CONSUME : InteractionResult.SUCCESS_SERVER;
    }
    static float weaponDamage(ItemStack stack, float fallback, double gemBonus) {
        double damage = RolledGear.weaponDamage(stack);
        return (float)((damage > 0 ? damage : fallback) + gemBonus);
    }
    static boolean canTarget(ServerPlayer player, Mob mob) {
        if (!mob.isAlive()) return false;
        var run = RunRelics.run(player);
        return run == null ? canPractice(player) && (mob instanceof Enemy || TrainingTargets.ownedBy(player, mob)) && !player.isAlliedTo(mob)
                : inRun(player) && RelicEffects.belongs(mob,run);
    }

    private static Mob target(ServerPlayer p,float range) { return target(p,range,mob -> canTarget(p,mob)); }
    static Mob target(ServerPlayer p,float range,java.util.function.Predicate<Mob> filter) {
        var start=p.getEyePosition();
        var end=p.level().clip(new ClipContext(start,start.add(p.getLookAngle().scale(range)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getLocation();
        var hit=ProjectileUtil.getEntityHitResult(p,start,end,new AABB(start,end).inflate(1), entity ->
                entity instanceof Mob mob && filter.test(mob),start.distanceToSqr(end));
        return hit!=null && hit.getEntity() instanceof Mob mob ? mob : null;
    }
    private static Vec3 emissionPoint(ServerPlayer p) {
        var eye = p.getEyePosition();
        var side = Vec3.directionFromRotation(0,p.getYRot() + (p.getMainArm() == HumanoidArm.RIGHT ? 90 : -90));
        var tip = eye.add(p.getLookAngle().scale(.65)).add(side.scale(.27)).add(0,-.19,0);
        return p.level().clip(new ClipContext(eye,tip,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getLocation();
    }

    static void trail(ServerPlayer p,Mob target,float range,SimpleParticleType particle) {
        var start=emissionPoint(p);
        var eye=p.getEyePosition();
        var end=target==null ? p.level().clip(new ClipContext(eye,eye.add(p.getLookAngle().scale(range)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getLocation() : target.getEyePosition();
        var delta=end.subtract(start);
        int steps=Math.min(32,Math.max(1,(int)delta.length()));
        for (int i=1;i<=steps;i++) {
            var at=start.add(delta.scale((double)i/steps));
            p.level().sendParticles(particle,at.x,at.y,at.z,1,0.02,0.02,0.02,0);
        }
    }
}
