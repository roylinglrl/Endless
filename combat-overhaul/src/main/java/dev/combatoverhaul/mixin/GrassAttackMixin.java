package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.combatoverhaul.client.GrassMelee;
import dev.combatoverhaul.client.WeaponSwing;
import dev.combatoverhaul.client.SwordInput;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.InputEvent;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.item.component.SwingAnimation;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Minecraft.class)
abstract class GrassAttackMixin {
    @ModifyExpressionValue(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getAttackAnimation()Lnet/minecraft/world/item/component/SwingAnimation;"))
    private SwingAnimation combat_overhaul$beginSwing(SwingAnimation original) {
        return WeaponSwing.prepare((Minecraft)(Object)this, original);
    }

    @WrapMethod(method = "startAttack")
    private boolean endless$attackThroughGrass(Operation<Boolean> original) {
        Minecraft game = (Minecraft)(Object)this;
        if (!SwordInput.beginClick(game)) return false;
        var previous = game.hitResult;
        var target = GrassMelee.attackTarget(game);
        if (target == previous) return original.call();
        game.hitResult = target;
        try {
            return original.call();
        } finally {
            game.hitResult = previous;
        }
    }

    @WrapOperation(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;attack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V"))
    private void combat_overhaul$aim(MultiPlayerGameMode mode, Player player, Entity target, Operation<Void> original,
            @Local InputEvent.InteractionKeyMappingTriggered input) {
        if (!input.shouldSwingHand() || !SwordInput.aim(target)) original.call(mode, player, target);
    }

    @WrapOperation(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void combat_overhaul$stroke(ClientPacketListener connection, Packet<?> punch, Operation<Void> original) {
        if (!SwordInput.commit()) original.call(connection, punch);
    }
}
