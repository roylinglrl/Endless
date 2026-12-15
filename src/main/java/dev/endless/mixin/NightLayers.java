package dev.endless.mixin;

import dev.endless.world.CursedNight;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnvironmentAttributeSystem.class)
abstract class NightLayers {
    @Inject(method="addDynamicLayers",at=@At("TAIL"))
    private static void endless$night(EnvironmentAttributeSystem.Builder builder,Level level,CallbackInfo ci) {
        CursedNight.install(builder,level);
    }
}
