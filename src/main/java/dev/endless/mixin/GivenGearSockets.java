package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.endless.player.NaturalGemSockets;
import net.minecraft.server.commands.GiveCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GiveCommand.class)
abstract class GivenGearSockets {
    @ModifyExpressionValue(method = "giveItem", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/ItemStack;copyWithCount(I)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack endless$newGift(ItemStack stack, @Local ServerPlayer player) {
        NaturalGemSockets.create(stack, player.level(), player.getRandom()::nextLong);
        return stack;
    }
}
