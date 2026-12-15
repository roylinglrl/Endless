package dev.endless.player;

import com.google.common.collect.MapMaker;
import java.util.Map;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LinearInterpolationHandler;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ReturningBladeProjectile extends Projectile implements ItemSupplier {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("endless", "returning_blade");
    private static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities("endless");
    private static final DeferredHolder<EntityType<?>, EntityType<ReturningBladeProjectile>> TYPE = ENTITIES.registerEntityType(
            ID.getPath(), ReturningBladeProjectile::new, MobCategory.MISC,
            builder -> builder.sized(0.35F, 0.25F).updateInterval(1).clientTrackingRange(5).noSummon().noSave().noLootTable());
    private static final EntityDataAccessor<ItemStack> WEAPON = SynchedEntityData.defineId(ReturningBladeProjectile.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Integer> HAND_SLOT = SynchedEntityData.defineId(ReturningBladeProjectile.class, EntityDataSerializers.INT);
    // Weak identity keys keep the integrated server's player and its client mirror independent.
    private static final Map<Player, Integer> ACTIVE = new MapMaker().weakKeys().makeMap();
    private static final int OUTWARD_TICKS = 10;
    private static final double RETURN_SPEED = 2.0;
    private int outwardTicks;
    private boolean refund;
    private int runSlot = -1;
    private long runSeed;
    private enum Flight { OUTWARD, RETURNING, CAUGHT }
    private Flight flight = Flight.OUTWARD;

    private ReturningBladeProjectile(EntityType<? extends ReturningBladeProjectile> type, Level level) {
        super(type, level);
    }

    public static void register(IEventBus bus) { ENTITIES.register(bus); }

    static boolean launch(ServerPlayer player, ItemStack weapon) {
        var run = RunRelics.run(player);
        if (isInFlight(player) || (!weapon.is(ArsenalItems.ARC_BLADE.get()) && !Arcana.canPractice(player) && !Arcana.inRun(player))) return false;
        var blade = new ReturningBladeProjectile(TYPE.get(), player.level());
        blade.setOwner(player);
        GemAttackDamage.snapshot(blade, player, weapon);
        if (weapon.is(ArsenalItems.ARC_BLADE.get())) {
            blade.getPersistentData().put("storm",ChainLightning.snapshot(player,weapon));
            blade.getPersistentData().putDouble("base",8+player.getRandom().nextFloat()*4);
            blade.refund=!player.hasInfiniteMaterials();
        }
        blade.setPos(player.getX(), player.getEyeY() - 0.12, player.getZ());
        var direction = player.getLookAngle();
        blade.shoot(direction.x, direction.y, direction.z, 1.6F, 0);
        blade.entityData.set(WEAPON, weapon.copyWithCount(1));
        blade.entityData.set(HAND_SLOT, player.getInventory().getSelectedSlot());
        if (run != null) {
            blade.runSlot = run.slot();
            blade.runSeed = run.seed();
        }
        if (!player.level().addFreshEntity(blade)) return false;
        ACTIVE.put(player, blade.getId());
        player.getCooldowns().addCooldown(weapon, 14);
        player.level().playSound(null, player.blockPosition(), SoundEvents.TRIDENT_THROW.value(), SoundSource.PLAYERS, 0.6F, 1.3F);
        return true;
    }

    private static ReturningBladeProjectile activeBlade(Player player) {
        Integer id = ACTIVE.get(player);
        if (id == null) return null;
        return player.level().getEntity(id) instanceof ReturningBladeProjectile blade && blade.isAlive() && blade.ownedBy(player) ? blade : null;
    }

    public static boolean isInFlight(Player player) { return activeBlade(player) != null; }

    public static boolean isThrownFromSelectedSlot(Player player) {
        var blade = activeBlade(player);
        return blade != null && blade.entityData.get(HAND_SLOT) == player.getInventory().getSelectedSlot();
    }

    @Override public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        if (getOwner() instanceof Player player) ACTIVE.put(player, getId());
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(WEAPON, ArsenalItems.KNIFE.get().getDefaultInstance());
        data.define(HAND_SLOT, -1);
    }

    @Override public ItemStack getItem() { return entityData.get(WEAPON); }
    @Override public ItemStack getWeaponItem() { return getItem(); }
    @Override public boolean canUsePortal(boolean ignorePassenger) { return false; }
    @Override protected InterpolationHandler createInterpolationHandler() { return LinearInterpolationHandler.create(this, 1); }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        if (flight == Flight.CAUGHT || !(getOwner() instanceof ServerPlayer player) || level != player.level() || player.hasDisconnected()
                || !canContinue(player) || tickCount > 50) {
            discard();
            return;
        }
        if (flight == Flight.RETURNING) {
            float side = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 90 : -90;
            var hand = player.getEyePosition().add(Vec3.directionFromRotation(0, player.getYRot() + side).scale(0.24)).add(0, -0.3, 0);
            var toOwner = hand.subtract(position());
            if (toOwner.lengthSqr() <= RETURN_SPEED * RETURN_SPEED) {
                flight = Flight.CAUGHT;
                setDeltaMovement(toOwner);
            } else setDeltaMovement(toOwner.normalize().scale(RETURN_SPEED));
            setPos(position().add(getDeltaMovement()));
            return;
        }
        var hit = ProjectileUtil.getHitResultOnMoveVector(this, entity -> entity instanceof Mob mob && (getItem().is(ArsenalItems.ARC_BLADE.get()) ? ChainLightning.enemy(player,mob) : Arcana.canTarget(player, mob)));
        setPos(hit.getLocation());
        if (hit instanceof EntityHitResult target) {
            if (getItem().is(ArsenalItems.ARC_BLADE.get()) && target.getEntity() instanceof Mob mob) {
                boolean marked=mob.hasEffect(StormState.PARALYSIS);
                boolean landed=ChainLightning.cast(player,mob,this,getPersistentData().getDoubleOr("base",8d),getPersistentData().getCompoundOrEmpty("storm"),0,
                        (source,amount)->mob.hurtServer(level,source,amount));
                if (!landed || !marked) { discard(); return; }
                // Commit the refund on contact so changing dimension during the return cannot lose a blade.
                if (refund) {
                    player.getInventory().placeItemBackInInventory(getItem().copyWithCount(1), net.minecraft.util.Prediction.SERVER_ONLY);
                    refund=false;
                }
            } else {
                var source = damageSources().thrown(this, player);
                target.getEntity().hurtServer(level, source, Arcana.weaponDamage(getItem(), 6, GemAttackDamage.atLaunch(this)));
            }
        }
        if (++outwardTicks >= OUTWARD_TICKS || hit.getType() != HitResult.Type.MISS) {
            if (getItem().is(ArsenalItems.ARC_BLADE.get()) && hit.getType()!=HitResult.Type.ENTITY) { discard(); return; }
            flight = Flight.RETURNING;
            level.playSound(null, blockPosition(), SoundEvents.TRIDENT_RETURN, SoundSource.PLAYERS, 0.45F, 1.35F);
        }
    }

    private boolean canContinue(ServerPlayer player) {
        if (runSlot < 0) return getItem().is(ArsenalItems.ARC_BLADE.get()) ? RunRelics.run(player)==null : Arcana.canPractice(player);
        var run = RunRelics.run(player);
        return run != null && run.slot() == runSlot && run.seed() == runSeed && Arcana.inRun(player);
    }
}
