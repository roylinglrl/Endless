package dev.endless.mixin;

import dev.endless.player.GemAttackDamage;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(FireworkRocketEntity.class)
abstract class GemFirework {
    @ModifyConstant(method = "dealExplosionDamage", constant = @Constant(floatValue = 5F, ordinal = 0))
    private float endless$rocketDamage(float base) {
        return base + (float)GemAttackDamage.atLaunch((FireworkRocketEntity)(Object)this);
    }
}
