package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.combatoverhaul.SwordCombat;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class SwordFinisher {
    @ModifyReturnValue(method = "getAttackStrengthScale", at = @At("RETURN"))
    private float combat_overhaul$fractionalBeat(float charge, float partialTick) {
        return charge < 1f && partialTick == .5f && (Object)this instanceof ServerPlayer player
                && SwordCombat.fullyChargedBeat(player) ? 1f : charge;
    }

    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean combat_overhaul$finish(Entity target, DamageSource source, float damage, Operation<Boolean> original) {
        if (!((Object)this instanceof ServerPlayer player)) return original.call(target, source, damage);
        boolean finisher = SwordCombat.finisher(player, target);
        boolean landed = original.call(target, source, finisher ? damage * 1.20f : damage);
        if (landed) SwordCombat.confirmImpact(player, target);
        if (landed && finisher) {
            var center = target.getBoundingBox().getCenter();
            player.level().playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, player.getSoundSource(), .75f, .72f);
            player.level().sendParticles(ParticleTypes.CRIT, center.x, center.y, center.z, 7, .14, .11, .14, .11);
        }
        return landed;
    }
}
