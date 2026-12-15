package dev.endless.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.endless.player.NaturalGemSockets;
import java.util.function.Consumer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

// These three entries construct new stacks. Dynamic entries may instead emit an existing inventory.
@Mixin(value = LootItem.class, targets = {
        "net.minecraft.world.level.storage.loot.entries.TagEntry$1", "net.minecraft.world.level.storage.loot.entries.TagEntry$2"})
abstract class NewLootSockets {
    @ModifyVariable(method = "createItemStack", at = @At("HEAD"), argsOnly = true)
    private Consumer<ItemStack> endless$newLoot(Consumer<ItemStack> original, @Local(argsOnly = true) LootContext context) {
        return stack -> {
            NaturalGemSockets.create(stack, context.getLevel(), context.getRandom()::nextLong);
            original.accept(stack);
        };
    }
}
