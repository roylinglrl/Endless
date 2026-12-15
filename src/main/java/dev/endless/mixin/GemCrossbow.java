package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.endless.player.GemAttackDamage;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CrossbowItem.class)
abstract class GemCrossbow {
    @ModifyReturnValue(method = "createProjectile", at = @At("RETURN"))
    private Projectile endless$rocketAttack(Projectile shot, Level level, LivingEntity shooter,
                                            ItemStack crossbow, ItemStack ammo, boolean crit) {
        if (!level.isClientSide() && shot instanceof FireworkRocketEntity)
            GemAttackDamage.snapshot(shot, shooter, crossbow);
        return shot;
    }
}
