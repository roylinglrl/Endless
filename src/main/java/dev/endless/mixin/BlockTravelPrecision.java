package dev.endless.mixin;

import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(BlockGetter.class)
public interface BlockTravelPrecision {
    @ModifyArg(method = "addCollisionsAlongTravel", at = @At(value = "INVOKE",
            target = "Ljava/lang/Math;clamp(DDD)D"), index = 1, require = 3)
    private static double endless$preciseBlockMinimum(double hit, double minimum, double maximum) {
        // In 26.4 the lower edge is computed as int + float. The upper edge is already double
        // and lies strictly inside the same block, even at the world border.
        return Math.floor(maximum) + (double) 1.0E-5F;
    }
}
