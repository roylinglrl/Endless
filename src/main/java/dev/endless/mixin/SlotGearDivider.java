package dev.endless.mixin;

import dev.endless.player.GearTooltipSections.Divider;
import dev.endless.player.GemTooltips;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientTooltipComponent.class)
interface SlotGearDivider {
    @Inject(method = "create(Lnet/minecraft/util/FormattedCharSequence;)Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent;",
            at = @At("HEAD"), cancellable = true)
    private static void endless$renderDivider(FormattedCharSequence line, CallbackInfoReturnable<ClientTooltipComponent> callback) {
        if (line == Divider.INSTANCE) callback.setReturnValue(Divider.INSTANCE);
        else if (GemTooltips.socketLine(line)) callback.setReturnValue(new GemTooltips.SocketRow(line));
    }
}
