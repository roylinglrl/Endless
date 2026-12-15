package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.endless.player.NaturalGemSockets;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.NormalCraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CrafterBlock.class)
abstract class CrafterSockets {
    @ModifyExpressionValue(method = "dispenseFrom", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack endless$newCraft(ItemStack stack, @Local(argsOnly = true) ServerLevel level, @Local RecipeHolder<?> recipe) {
        if (recipe.value() instanceof NormalCraftingRecipe) NaturalGemSockets.create(stack, level, level.getRandom()::nextLong);
        return stack;
    }
}
