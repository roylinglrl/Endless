package dev.endless.mixin;

import dev.endless.player.StormWeapons;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class StormPunch {
    @Inject(method="handlePunch",at=@At("RETURN"))
    private void endless$advanceStroke(ServerboundPunchPacket packet, CallbackInfo ci) {
        StormWeapons.punch(((ServerGamePacketListenerImpl)(Object)this).player);
    }
}
