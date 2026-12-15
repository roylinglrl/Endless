package dev.endless.client;

import dev.endless.world.RoundCricket;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class RoundCricketRenderer extends MobRenderer<RoundCricket, RoundCricketRenderer.State, RoundCricketModel> {
    private static final Identifier TEXTURE = RoundCricket.ID.withPath(path -> "textures/entity/" + path + ".png");

    public static final class State extends LivingEntityRenderState {
        public float airTicks = -1;
        public float landingTicks = 10;
        public float swing;
        public float hurt;
        public float phase;
    }

    private RoundCricketRenderer(EntityRendererProvider.Context context) {
        super(context, new RoundCricketModel(), 0.42F);
    }

    @SubscribeEvent public static void register(RegisterEvent event) {
        EntityRendererProvider<RoundCricket> provider = RoundCricketRenderer::new;
        event.register(ClientRegistries.ENTITY_RENDERER, RoundCricket.ID, () -> provider);
    }

    @Override public State createRenderState() { return new State(); }
    @Override public Identifier getTextureLocation(State state) { return TEXTURE; }

    @Override public void extractRenderState(RoundCricket entity, State state, float partial) {
        super.extractRenderState(entity, state, partial);
        state.phase = (entity.getId() % 97) * 1.7F;
        state.airTicks = entity.airTicks(partial);
        state.landingTicks = entity.ticksSinceLanding(partial);
        state.swing = entity.getSwingAnimation(partial);
        state.hurt = Math.clamp((entity.hurtTime - partial) / 10F, 0F, 1F);
    }
}
