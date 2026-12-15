package dev.endless.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.endless.player.ReturningBladeProjectile;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.ThrownItemRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class ReturningBladeRenderer extends EntityRenderer<ReturningBladeProjectile, ThrownItemRenderState> {
    private final ItemModelResolver models;

    private ReturningBladeRenderer(EntityRendererProvider.Context context) {
        super(context);
        models = context.getItemModelResolver();
    }

    @SubscribeEvent public static void register(RegisterEvent event) {
        EntityRendererProvider<ReturningBladeProjectile> provider = ReturningBladeRenderer::new;
        event.register(ClientRegistries.ENTITY_RENDERER, ReturningBladeProjectile.ID, () -> provider);
    }

    @Override public ThrownItemRenderState createRenderState() { return new ThrownItemRenderState(); }

    @Override public void extractRenderState(ReturningBladeProjectile blade, ThrownItemRenderState state, float partialTick) {
        super.extractRenderState(blade, state, partialTick);
        models.updateForNonLiving(state.item, blade.getItem(), ItemDisplayContext.FIXED, blade);
    }

    @Override public void submit(ThrownItemRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        pose.pushPose();
        pose.rotate(camera.orientation);
        pose.rotateDegrees(Axis.XP, 22);
        pose.rotateDegrees(Axis.ZP, state.ageInTicks * 40);
        state.item.submit(pose, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        pose.popPose();
        super.submit(state, pose, collector, camera);
    }
}
