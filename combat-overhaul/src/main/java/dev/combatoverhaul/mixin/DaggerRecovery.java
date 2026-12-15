package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.combatoverhaul.WeaponFamily;
import dev.combatoverhaul.SwordCombat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class DaggerRecovery {
    // Let this attacker land a recovered follow-up even when their weapon cycles faster
    // than vanilla's ten-tick hurt window. Other incoming attacks still see the real timer.
    @ModifyExpressionValue(method="hurtServer", at=@At(value="FIELD", ordinal=0,
            target="Lnet/minecraft/world/entity/LivingEntity;damageCooldownTime:I"))
    private int combat_overhaul$recoveredStab(int timer, @Local(argsOnly=true) DamageSource source) {
        if (timer <= 10 || !source.is(DamageTypes.PLAYER_ATTACK)
                || !(source.getDirectEntity() instanceof ServerPlayer player) || source.getEntity() != player
                || player.getAttackStrengthScale(.5f) < .99999f) return timer;
        var target = (LivingEntity)(Object)this;
        if (WeaponFamily.of(player.getMainHandItem()) != WeaponFamily.DAGGER && !SwordCombat.followUp(player, target)) return timer;
        var previous = target.getLastDamageSource();
        return previous != null && previous.getDirectEntity() == player ? 10 : timer;
    }
}
