package dev.endless.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface DamageCooldownAccess {
    @Accessor("lastHurt") float endless$getLastHurt();
    @Accessor("lastHurt") void endless$setLastHurt(float value);
}
