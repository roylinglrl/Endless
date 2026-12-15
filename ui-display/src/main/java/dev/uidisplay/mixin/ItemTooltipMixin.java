package dev.uidisplay.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.uidisplay.ItemQuality;
import dev.uidisplay.TooltipFrame;
import dev.uidisplay.UiDisplayConfig;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTextTooltip;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiGraphicsExtractor.class)
abstract class ItemTooltipMixin {
    private static final String ITEM_TOOLTIP =
            "tooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;ILnet/minecraft/world/item/ItemStack;)V";

    @WrapOperation(method = ITEM_TOOLTIP, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/tooltip/TooltipRenderUtil;extractTooltipBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIILnet/minecraft/resources/Identifier;)V"))
    private void uiDisplay$decorateItem(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            @Nullable Identifier style, Operation<Void> original, @Local(argsOnly = true) ItemStack stack,
            @Share("uiDisplayCenteredWidth") LocalIntRef centeredWidth) {
        original.call(graphics, x, y, width, height, style);
        if (stack.isEmpty()) return;
        if (UiDisplayConfig.centerItemTooltips()) centeredWidth.set(width);
        if (UiDisplayConfig.qualityBorders()) TooltipFrame.draw(graphics, x, y, width, height, ItemQuality.of(stack));
    }

    @WrapOperation(method = ITEM_TOOLTIP, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent;extractText(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;II)V"))
    private void uiDisplay$alignItemText(ClientTooltipComponent line, GuiGraphicsExtractor graphics,
            Font font, int x, int y, Operation<Void> original, @Share("uiDisplayCenteredWidth") LocalIntRef centeredWidth) {
        int width = centeredWidth.get();
        if (width > 0 && line instanceof ClientTextTooltip) x += (width - line.getWidth(font)) / 2;
        original.call(line, graphics, font, x, y);
    }
}
