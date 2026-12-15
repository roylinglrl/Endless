package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.endless.player.ArsenalItems;
import dev.endless.player.NaturalGemSockets;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.NormalCraftingRecipe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CraftingMenu.class)
abstract class ExpeditionCrafting {
    // Vanilla uses this path for inventory crafting, workbenches, recipe-book placement and shift-click.
    @ModifyExpressionValue(method="slotChangedCraftingGrid", at=@At(value="INVOKE", target=
            "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack endless$expeditionResult(ItemStack result,@Local(argsOnly=true) Player player, @Local CraftingRecipe recipe) {
        if (!(player instanceof ServerPlayer server)) return result;
        var gear = ArsenalItems.craftingResult(server, result);
        if (recipe instanceof NormalCraftingRecipe) NaturalGemSockets.craftingPreview(server, gear);
        return gear;
    }
}
