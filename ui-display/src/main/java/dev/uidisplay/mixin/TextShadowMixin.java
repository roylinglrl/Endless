package dev.uidisplay.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.uidisplay.UiDisplayConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.client.gui.Font$PreparedTextBuilder")
abstract class TextShadowMixin {
    @ModifyReturnValue(method = "getShadowColor", at = @At("RETURN"))
    private int uiDisplay$textShadowColor(int original) {
        return UiDisplayConfig.smoothFont() ? 0 : original;
    }
}
