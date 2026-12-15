package dev.endless.mixin;

import dev.endless.client.CodexScreen;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(GuiRenderer.class)
public abstract class CodexSilhouetteColor {
    // Color the final baked icon so layered models, enchantments and block models share the same mask.
    @ModifyConstant(method = "submitBlitFromItemAtlas", constant = @Constant(intValue = -1))
    private int endless$codexColor(int color, GuiItemRenderState item, GuiItemAtlas.SlotView slot) {
        return item.itemStackRenderState() instanceof CodexScreen.Silhouette ? 0xff000000 : color;
    }
}
