package dev.combatoverhaul.mixin;

import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ItemStackRenderState.class)
public interface ItemGripLayer {
    @Invoker("firstLayer")
    ItemStackRenderState.LayerRenderState combat_overhaul$firstLayer();
}
