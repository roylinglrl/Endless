package dev.uidisplay.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.font.GlyphProvider;
import dev.uidisplay.ScaledFont;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FontManager.class)
abstract class FontDensityMixin {
    @Shadow private static Set<FontOption> getFontOptions(Options options) { throw new AssertionError(); }

    @WrapOperation(method = "createFontSet", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/font/FontSet;reload(Ljava/util/List;Ljava/util/Set;)V"))
    private void uiDisplay$setPixelDensity(FontSet font, List<GlyphProvider.Conditional> providers, Set<FontOption> options,
                                           Operation<Void> original, @Local(argsOnly = true) Identifier id) {
        if (ScaledFont.ID.equals(id)) {
            providers = ScaledFont.attach(font, providers, () -> getFontOptions(Minecraft.getInstance().options));
        }
        original.call(font, providers, options);
    }

    @Inject(method = {"apply", "close"}, at = @At("HEAD"))
    private void uiDisplay$releaseFace(CallbackInfo ci) {
        ScaledFont.close();
    }
}
