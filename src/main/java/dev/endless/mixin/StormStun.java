package dev.endless.mixin;

import dev.endless.player.StormState;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
abstract class StormStun {
    @Inject(method="serverAiStep",at=@At("HEAD"),cancellable=true)
    private void endless$stun(CallbackInfo ci) {
        if (((Mob)(Object)this).hasEffect(StormState.STUN)) ci.cancel();
    }
}
