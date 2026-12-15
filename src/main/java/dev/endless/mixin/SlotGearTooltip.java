package dev.endless.mixin;

import dev.endless.player.GearTooltipSections;
import dev.endless.player.RolledGear;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Tooltip.class)
abstract class SlotGearTooltip {
    @Shadow @Final private ItemStack item;
    @Shadow @Final private Component title;
    @Shadow @Final private List<Component> messages;
    @Shadow @Final private boolean splitLines;
    @Shadow private List<FormattedCharSequence> cachedTooltip;
    @Shadow private int cachedTitleLineCount;
    @Shadow private Language splitWithLanguage;

    @Inject(method = "toCharSequence", at = @At("HEAD"))
    private void endless$groupSlotTooltip(Minecraft minecraft, CallbackInfoReturnable<List<FormattedCharSequence>> callback) {
        var language = Language.getInstance();
        if (title == null || (cachedTooltip != null && splitWithLanguage == language) || !RolledGear.isRolled(item)) return;
        var body = GearTooltipSections.widgetBody(minecraft, item, title, messages, splitLines);
        if (body == null) return;
        var lines = new ArrayList<>(splitLines ? Tooltip.splitTooltip(minecraft, title) : List.of(title.getVisualOrderText()));
        cachedTitleLineCount = lines.size();
        lines.addAll(body);
        cachedTooltip = lines;
        splitWithLanguage = language;
    }
}
