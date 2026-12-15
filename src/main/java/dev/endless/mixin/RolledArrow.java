package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.endless.player.GemAttackDamage;
import dev.endless.player.GearCombat;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
abstract class RolledArrow {
    @Inject(method = "setOwner", at = @At("HEAD"))
    private void endless$captureAttack(Entity owner, CallbackInfo ci) {
        var arrow = (AbstractArrow)(Object)this;
        if (!arrow.level().isClientSide() && arrow.getOwner() == null && owner instanceof LivingEntity shooter)
            GemAttackDamage.snapshot(arrow, shooter, arrow.getWeaponItem());
    }

    @ModifyExpressionValue(method = "onHitEntity", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;baseDamage:D"))
    private double endless$weaponDamage(double arrowBase) {
        var arrow = (AbstractArrow)(Object)this;
        return arrow.level().isClientSide() ? arrowBase : GearCombat.rangedDamage(arrow, arrowBase);
    }

    @WrapOperation(method = "onHitEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;ceil(D)I"))
    private int endless$gemDamage(double unrounded, Operation<Integer> original) {
        var arrow = (AbstractArrow)(Object)this;
        // Fully drawn arrows travel at speed 3. Preserve vanilla velocity scaling and round only once.
        double amount = GemAttackDamage.atLaunch(arrow) * arrow.getDeltaMovement().length() / 3;
        return original.call(Math.clamp(unrounded + amount, 0.0, Integer.MAX_VALUE));
    }

    @WrapOperation(method = "onHitEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean endless$projectileHit(Entity target, DamageSource source, float damage, Operation<Boolean> original) {
        var arrow = (AbstractArrow)(Object)this;
        return dev.endless.player.StormWeapons.arrow(arrow, target, source, damage,
                (type, amount) -> original.call(target, type, amount));
    }
}
