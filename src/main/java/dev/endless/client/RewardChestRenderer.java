package dev.endless.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.endless.world.RewardChest;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.object.chest.ChestModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class RewardChestRenderer implements BlockEntityRenderer<RewardChest.Display, RewardChestRenderer.State> {
    private static final Identifier TEXTURE = Identifier.parse("endless:textures/entity/reward_chest.png");
    private final ChestModel model;

    public static final class State extends BlockEntityRenderState {
        private int tint;
        private float openness;
    }

    private RewardChestRenderer(BlockEntityRendererProvider.Context context) {
        model = new ChestModel(context.bakeLayer(ModelLayers.CHEST));
    }

    @SubscribeEvent public static void register(RegisterEvent event) {
        BlockEntityRendererProvider<RewardChest.Display, State> provider = RewardChestRenderer::new;
        event.register(ClientRegistries.BLOCK_ENTITY_RENDERER, RewardChest.ID, () -> provider);
    }

    @Override public State createRenderState() { return new State(); }

    @Override public void extractRenderState(RewardChest.Display display, State state, float partialTick, Vec3 camera,
                                             ModelFeatureRenderer.CrumblingOverlay overlay) {
        BlockEntityRenderer.super.extractRenderState(display, state, partialTick, camera, overlay);
        state.tint = display.locked() ? 0xFFD95448 : display.opened() ? 0xFF96989B : 0xFFFFC449;
        float closed = 1 - display.openness(partialTick);
        state.openness = 1 - closed * closed * closed;
    }

    @Override public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        pose.pushPose();
        pose.mulPose(ChestRenderer.modelTransformation(Direction.NORTH));
        collector.submitModel(model, state.openness, pose, model.renderType(TEXTURE), state.lightCoords,
                OverlayTexture.NO_OVERLAY, state.tint, null, 0);
        pose.popPose();
    }
}
