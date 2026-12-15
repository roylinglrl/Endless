package dev.endless.player;

import dev.endless.player.StaffSpells.Skill;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LinearInterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The server sweeps one segment per tick. Clients build the entire trail from the interpolated head. */
public final class SpellFlight extends Projectile {
    public static final Identifier ID = Identifier.parse("endless:spell_flight");
    private static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities("endless");
    private static final DeferredHolder<EntityType<?>, EntityType<SpellFlight>> TYPE = ENTITIES.registerEntityType(
            ID.getPath(), SpellFlight::new, MobCategory.MISC,
            b -> b.sized(.26f,.26f).updateInterval(1).clientTrackingRange(5).noSummon().noSave().noLootTable());
    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(SpellFlight.class, EntityDataSerializers.INT);
    private static final Skill[] SKILLS = Skill.values();
    private Vec3 origin = Vec3.ZERO;
    private double remaining;
    private float damage;
    private int slot = -1;
    private long seed;

    private SpellFlight(EntityType<? extends SpellFlight> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }
    static void register(IEventBus bus) { ENTITIES.register(bus); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder data) { data.define(KIND, Skill.SPARK.ordinal()); }
    @Override protected InterpolationHandler createInterpolationHandler() { return LinearInterpolationHandler.create(this, 1); }
    @Override public boolean canUsePortal(boolean ignorePassenger) { return false; }
    public Skill skill() { return SKILLS[entityData.get(KIND)]; }
    public Vec3 origin() { return origin; }
    @Override public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        origin = position();
    }

    static boolean launch(ServerPlayer player, Skill skill, Arcana.Spell spell) {
        var shot = new SpellFlight(TYPE.get(), player.level());
        shot.setOwner(player);
        shot.entityData.set(KIND, skill.ordinal());
        shot.origin = player.getEyePosition();
        shot.setPos(shot.origin);
        double speed = skill == Skill.SPARK ? .95 : skill == Skill.FIREBALL ? 1.1 : .9;
        shot.setDeltaMovement(player.getLookAngle().scale(speed));
        shot.remaining = spell.range();
        shot.damage = spell.power() + (skill == Skill.VINES ? 0 : player.getRandom().nextInt(3)-1);
        var run = RunRelics.run(player);
        if (run != null) {
            shot.slot = run.slot();
            shot.seed = run.seed();
        }
        return player.level().addFreshEntity(shot);
    }

    private boolean validCaster(ServerPlayer player) {
        if (player.level()!=level() || !player.isAlive() || player.isSpectator() || player.hasDisconnected()) return false;
        var run = RunRelics.run(player);
        if (run == null) return slot == -1 && Arcana.canPractice(player);
        return slot == run.slot() && run.seed() == seed && Arcana.inRun(player);
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        if (tickCount > 80 || !(getOwner() instanceof ServerPlayer p) || !validCaster(p)) {
            discard();
            return;
        }
        var start = position();
        var velocity = getDeltaMovement();
        double speed = velocity.length();
        var end = start.add(speed > remaining ? velocity.scale(remaining/speed) : velocity);
        var block = level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        end = block.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(level, p, start, end, new AABB(start,end).inflate(.5),
                e -> e instanceof LivingEntity living && ChainLightning.enemy(p, living), .13f);
        if (hit != null) end = hit.getLocation();
        setPos(end);
        remaining -= speed;
        if (hit != null) impact(p,level,(LivingEntity)hit.getEntity());
        if (hit != null || block.getType() != HitResult.Type.MISS) {
            var effect = switch (skill()) {
                case FIREBALL -> ParticleTypes.FLAME;
                case VINES -> ParticleTypes.HAPPY_VILLAGER;
                default -> ParticleTypes.ELECTRIC_SPARK;
            };
            level.sendParticles(effect,end.x,end.y,end.z,7,.1,.1,.1,.045);
            discard();
        } else if (remaining <= 0) discard();
    }

    private void impact(ServerPlayer p, ServerLevel level, LivingEntity target) {
        Skill skill = skill();
        var type = skill == Skill.FIREBALL ? DamageTypes.FIREBALL : DamageTypes.INDIRECT_MAGIC;
        if (!target.hurtServer(level,p.damageSources().source(type,this,p),damage)) return;
        if (skill == Skill.FIREBALL) target.igniteForSeconds(4);
        if (skill == Skill.VINES) {
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS,80,0),p);
            target.addEffect(new MobEffectInstance(MobEffects.POISON,80,0),p);
        }
    }
}
