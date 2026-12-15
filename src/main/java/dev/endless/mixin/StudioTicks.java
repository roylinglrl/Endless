package dev.endless.mixin;

import dev.endless.world.BuildingStudio;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep leaves, plants, ice and liquids in a draft stable while nearby plots are being edited. */
@Mixin(ServerLevel.class)
abstract class StudioTicks {
    @Inject(method={"tickChunk","tickFluid","tickBlock"},at=@At("HEAD"),cancellable=true)
    private void endless$freezeStudio(CallbackInfo ci) {
        if(((ServerLevel)(Object)this).dimension()==BuildingStudio.DIMENSION) ci.cancel();
    }
}
