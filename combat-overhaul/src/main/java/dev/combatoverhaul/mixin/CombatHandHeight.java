package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.combatoverhaul.client.WeaponSwing;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FirstPersonHandsAndItems.class)
abstract class CombatHandHeight {
    @ModifyExpressionValue(method="tick", at=@At(value="INVOKE", target="Lnet/minecraft/client/player/LocalPlayer;getItemSwapScale(F)F"))
    private float combat_overhaul$holdAtCombatHeight(float original, @Local(argsOnly=true) LocalPlayer player) {
        // A genuine stack swap still uses the renderer's separate re-equip branch.
        return WeaponSwing.recovering(player) ? 1f : original;
    }
}
