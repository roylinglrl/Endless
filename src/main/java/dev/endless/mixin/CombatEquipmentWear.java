package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.endless.player.ExpeditionEquipment;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemStack.class)
abstract class CombatEquipmentWear {
    @ModifyReturnValue(method = "isDamageableItem", at = @At("RETURN"))
    private boolean endless$canWear(boolean damageable) {
        return damageable && !ExpeditionEquipment.withoutWear((ItemStack)(Object)this);
    }
}
