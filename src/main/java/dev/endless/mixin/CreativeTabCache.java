package dev.endless.mixin;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CreativeModeTabs.class)
public interface CreativeTabCache {
    @Accessor("CACHED_PARAMETERS")
    static void endless$setParameters(CreativeModeTab.ItemDisplayParameters parameters) { throw new AssertionError(); }
}
