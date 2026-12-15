package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.endless.player.AffixTooltipPreview;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ItemStack.class)
abstract class AffixTooltipView {
    @ModifyReceiver(method = "getTooltipLines", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;addDetailsToTooltip(Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/item/component/TooltipDisplay;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/TooltipFlag;Ljava/util/function/Consumer;)V"))
    private ItemStack endless$previewDetails(ItemStack stack, Item.TooltipContext context, TooltipDisplay display,
            Player player, TooltipFlag flags, Consumer<Component> lines, @Share("preview") LocalRef<ItemStack> preview) {
        var view = AffixTooltipPreview.forViewer(stack, player);
        preview.set(view);
        return view;
    }

    @ModifyArg(method = "getTooltipLines", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/EventHooks;onItemTooltip(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Ljava/util/List;Lnet/minecraft/world/item/TooltipFlag;Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/item/component/TooltipDisplay;)Lnet/neoforged/neoforge/event/entity/player/ItemTooltipEvent;"), index = 0)
    private ItemStack endless$previewEvent(ItemStack stack, @Share("preview") LocalRef<ItemStack> preview) {
        return preview.get();
    }
}
