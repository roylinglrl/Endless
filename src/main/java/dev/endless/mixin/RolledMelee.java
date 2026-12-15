package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.endless.player.GemAttackDamage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Player.class)
abstract class RolledMelee {
    @ModifyVariable(method = "startAutoSpinAttack", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float endless$riptideDamage(float base, @Local(argsOnly = true) ItemStack trident) {
        return base + (float)GemAttackDamage.weaponAndArmor(trident, (Player)(Object)this);
    }

    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean endless$primaryHit(Entity target, DamageSource source, float damage, Operation<Boolean> original,
                                       @Local(ordinal = 0) ItemStack weapon, @Local CriticalHitEvent crit) {
        if (!((Object)this instanceof ServerPlayer player)) return original.call(target, source, damage);
        float charge = player.getAttackStrengthScale(0.5F);
        double scale = (0.2 + 0.8 * charge * charge) * (crit.isCriticalHit() ? crit.getDamageMultiplier() : 1);
        return dev.endless.player.StormWeapons.melee(player, weapon, target, source, damage, scale,
                (type, amount) -> original.call(target, type, amount));
    }
}
