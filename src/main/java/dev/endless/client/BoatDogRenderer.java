package dev.endless.client;

import dev.endless.world.BoatDog;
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
public final class BoatDogRenderer extends MobRenderer<BoatDog, BoatDogRenderer.State, BoatDogModel> {
    private static final Identifier TEXTURE = BoatDog.ID.withPath(path -> "textures/entity/" + path + ".png");

    public static final class State extends LivingEntityRenderState {
        public float swing;
        public float hurt;
        public float phase;
    }

    private BoatDogRenderer(EntityRendererProvider.Context context) {
        super(context, new BoatDogModel(), 0.62F);
    }

    @SubscribeEvent public static void register(RegisterEvent event) {
        EntityRendererProvider<BoatDog> provider = BoatDogRenderer::new;
        event.register(ClientRegistries.ENTITY_RENDERER, BoatDog.ID, () -> provider);
    }

    @Override public State createRenderState() { return new State(); }
    @Override public Identifier getTextureLocation(State state) { return TEXTURE; }

    @Override public void extractRenderState(BoatDog entity, State state, float partial) {
        super.extractRenderState(entity, state, partial);
        state.phase = (entity.getId() % 97) * 1.7F;
        state.swing = entity.getSwingAnimation(partial);
        state.hurt = Math.clamp((entity.hurtTime - partial) / 10F, 0F, 1F);
    }
}
