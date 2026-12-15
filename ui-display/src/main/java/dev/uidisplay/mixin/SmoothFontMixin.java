package dev.uidisplay.mixin;

import dev.uidisplay.UiDisplayConfig;
import dev.uidisplay.ScaledFont;
import net.minecraft.network.chat.FontDescription;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(targets = "net.minecraft.client.gui.font.FontManager$CachedFontProvider")
abstract class SmoothFontMixin {
    @Unique
    private static final FontDescription.Resource uiDisplay$smooth =
            new FontDescription.Resource(ScaledFont.ID);

    // Select before the vanilla cache so measurements and rendering follow the same configuration.
    @ModifyVariable(method = "glyphs", at = @At("HEAD"), argsOnly = true)
    private FontDescription uiDisplay$selectFont(FontDescription font) {
        return FontDescription.DEFAULT.equals(font) && UiDisplayConfig.smoothFont() ? uiDisplay$smooth : font;
    }
}
