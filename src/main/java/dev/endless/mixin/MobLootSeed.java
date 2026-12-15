package dev.endless.mixin;

import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Mob.class)
public interface MobLootSeed {
    @Accessor("lootTableSeed")
    void endless$setLootSeed(long seed);
}
