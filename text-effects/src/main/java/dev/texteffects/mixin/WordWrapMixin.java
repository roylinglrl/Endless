package dev.texteffects.mixin;

import dev.texteffects.LightningWords;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(StringSplitter.class)
abstract class WordWrapMixin {
    @ModifyVariable(method = "splitLines(Lnet/minecraft/network/chat/FormattedText;ILnet/minecraft/network/chat/Style;Ljava/util/function/BiConsumer;)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private FormattedText textEffects$beforeWrap(FormattedText value, FormattedText input, int width, Style initialStyle) {
        return LightningWords.beforeWrap(value, initialStyle);
    }
}
