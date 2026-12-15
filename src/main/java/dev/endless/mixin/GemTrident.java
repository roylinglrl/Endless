package dev.endless.mixin;

import dev.endless.player.GemAttackDamage;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(ThrownTrident.class)
abstract class GemTrident {
    @ModifyConstant(method = "onHitEntity", constant = @Constant(floatValue = 8.0F))
    private float endless$attackDamage(float base) {
        return base + (float)GemAttackDamage.atLaunch((ThrownTrident)(Object)this);
    }
}
