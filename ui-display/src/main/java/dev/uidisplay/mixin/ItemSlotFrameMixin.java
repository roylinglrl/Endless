package dev.uidisplay.mixin;

import dev.uidisplay.ItemQuality;
import dev.uidisplay.UiDisplayConfig;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphicsExtractor.class)
abstract class ItemSlotFrameMixin {
    @Inject(method = "itemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V",
            at = @At("HEAD"))
    private void uiDisplay$drawFrame(Font font, ItemStack stack, int x, int y, String count, CallbackInfo ci) {
        if (!stack.isEmpty() && UiDisplayConfig.qualityBorders()) {
            var graphics = (GuiGraphicsExtractor)(Object)this;
            graphics.blitSprite(GuiPipeline.TEXTURED, ItemQuality.of(stack).slotSprite(), x - 1, y - 1, 18, 18);
        }
    }
}
