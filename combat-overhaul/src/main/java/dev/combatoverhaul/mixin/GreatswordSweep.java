package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.combatoverhaul.WeaponFamily;
import java.util.Comparator;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class GreatswordSweep {
    @WrapOperation(method="doSweepAttack(Lnet/minecraft/world/entity/Entity;FLnet/minecraft/world/damagesource/DamageSource;FLnet/minecraft/world/phys/AABB;)V",
            at=@At(value="INVOKE", target="Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<LivingEntity> combat_overhaul$arc(Level level, Class<LivingEntity> type, AABB originalBox,
            Operation<List<LivingEntity>> original, @Local(argsOnly=true) Entity primary) {
        Player player = (Player)(Object)this;
        if (WeaponFamily.of(player.getMainHandItem()) != WeaponFamily.GREATSWORD)
            return original.call(level, type, originalBox);
        double reach = player.entityInteractionRange();
        var look = player.getLookAngle();
        var eye = player.getEyePosition();
        return level.getEntitiesOfClass(type, player.getBoundingBox().inflate(reach), e ->
                e != player && e != primary && e.isAlive() && e.isAttackable() && !e.isSpectator() && !player.isAlliedTo(e)
                && !(e instanceof ArmorStand stand && stand.isMarker())
                && !(e instanceof Player other && (!player.canHarmPlayer(other) || other.isCreative()))
                && !(e instanceof TamableAnimal pet && pet.isOwnedBy(player))
                && player.distanceToSqr(e) < reach * reach && player.hasLineOfSight(e)
                && e.getBoundingBox().getCenter().subtract(eye).normalize().dot(look) >= .42)
                .stream().sorted(Comparator.comparingDouble((LivingEntity e) -> e.distanceToSqr(primary))
                        .thenComparingInt(Entity::getId)).limit(3).toList();
    }
}
