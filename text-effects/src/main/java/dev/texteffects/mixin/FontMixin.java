package dev.texteffects.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.texteffects.LightningWords;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Font.class)
abstract class FontMixin {
    @WrapOperation(method = "prepareText(Ljava/lang/String;FFIZI)Lnet/minecraft/client/gui/Font$PreparedText;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/StringDecomposer;iterateFormatted(Ljava/lang/String;Lnet/minecraft/network/chat/Style;Lnet/minecraft/util/FormattedCharSink;)Z"))
    private boolean textEffects$plain(String text, Style style, FormattedCharSink output, Operation<Boolean> original) {
        return LightningWords.emit(sink -> original.call(text, style, sink), output);
    }

    @WrapOperation(method = {"prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;", "prepare8xTextOutline"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/FormattedCharSequence;accept(Lnet/minecraft/util/FormattedCharSink;)Z"))
    private boolean textEffects$formatted(FormattedCharSequence text, FormattedCharSink output, Operation<Boolean> original) {
        return LightningWords.emit(sink -> original.call(text, sink), output);
    }

    @WrapOperation(method = "lambda$prepare8xTextOutline$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/chat/Style;withColor(I)Lnet/minecraft/network/chat/Style;"))
    private Style textEffects$outlineColor(Style style, int color, Operation<Style> original) {
        return original.call(style, LightningWords.phase(style) >= 0 ? 0 : color);
    }
}
