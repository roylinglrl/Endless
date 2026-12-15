package dev.texteffects.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.texteffects.LightningWords;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.gui.Font$PreparedTextBuilder")
abstract class GlyphBuilderMixin {
    @Unique private List<TextRenderable.Styled> textEffects$outlines;
    @Shadow protected abstract void markSize(float left, float top, float right, float bottom);

    @WrapOperation(method = "accept(ILnet/minecraft/network/chat/Style;Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;createGlyph(FFIILnet/minecraft/network/chat/Style;FF)Lnet/minecraft/client/gui/font/TextRenderable$Styled;"))
    private TextRenderable.Styled textEffects$glyph(BakedGlyph glyph, float x, float y, int color, int shadow,
            Style style, float boldOffset, float shadowOffset, Operation<TextRenderable.Styled> original) {
        int phase = LightningWords.phase(style);
        if (phase < 0) return original.call(glyph, x, y, color, shadow, style, boldOffset, shadowOffset);
        int alpha = color & 0xff000000;
        int gold = alpha | LightningWords.animatedColor(phase, Util.getMillis());
        var face = original.call(glyph, x, y, gold, 0, style, boldOffset, shadowOffset);
        if (face == null) return null;
        if (textEffects$outlines == null) textEffects$outlines = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) continue;
                var edge = glyph.createGlyph(x + dx * .75f, y + dy * .75f, alpha, 0, style, boldOffset, shadowOffset);
                if (edge != null) textEffects$outlines.add(edge);
            }
        }
        markSize(face.left() - .75f, face.top() - .75f, face.right() + .75f, face.bottom() + .75f);
        return face;
    }

    // Draw every edge after the text background and before any face, including adjacent letters.
    @Inject(method = "visit", at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;", ordinal = 0))
    private void textEffects$edges(Font.GlyphVisitor visitor, CallbackInfo ci) {
        if (textEffects$outlines != null) textEffects$outlines.forEach(visitor::acceptRenderable);
    }
}
