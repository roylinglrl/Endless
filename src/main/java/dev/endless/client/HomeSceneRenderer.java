package dev.endless.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.endless.housing.RoomModel;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.AbstractChestBlock;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent;
import org.joml.Matrix4f;
import org.joml.Vector2f;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class HomeSceneRenderer {
    public record Tile(int dx, int dz, int rotation, RoomModel model) {}

    public record Camera(float screenX, float screenY, float scale, float yaw, float pitch) {
        public Vector2f project(float x, float y, float z) {
            var m = new Matrix4f().translation(screenX, screenY, 0).scale(scale, -scale, scale)
                    .rotateX((float)Math.toRadians(pitch)).rotateY((float)Math.toRadians(yaw));
            return new Vector2f(m.m00()*x + m.m10()*y + m.m20()*z + m.m30(), m.m01()*x + m.m11()*y + m.m21()*z + m.m31());
        }
    }

    private record Face(float x, float y, float z, BakedQuad quad, QuadInstance lighting) {
        void emit(PoseStack.Pose pose, VertexConsumer vertices) {
            var normal = quad.direction().getUnitVec3f();
            for (int i = 0; i < 4; i++) {
                var v = quad.position(i);
                long uv = quad.packedUV(i);
                vertices.addVertex(pose,x + v.x(),y + v.y(),z + v.z())
                        .setColor(ARGB.scaleRGB(lighting.getColor(),lighting.getBrightness(i)))
                        .setUv(UVPair.unpackU(uv),UVPair.unpackV(uv))
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(15728880)
                        .setNormal(pose,normal.x(),normal.y(),normal.z());
            }
        }
    }

    private record Special(BlockPos position, BlockEntityRenderState state) {}
    private static final class Mesh {
        final Map<ChunkSectionLayer,List<Face>> layers = new EnumMap<>(ChunkSectionLayer.class);
        final List<Special> specials = new ArrayList<>();
        int size;
        void add(ChunkSectionLayer layer, float x, float y, float z, BakedQuad quad, QuadInstance lighting) {
            layers.computeIfAbsent(layer, k -> new ArrayList<>()).add(new Face(x,y,z,quad,lighting));
            size++;
        }
    }

    private static final Map<RoomModel,Mesh> meshes = new LinkedHashMap<>(32, .75f, true);
    private static int faceCount;
    private static Object modelSet;
    private static long generation;
    private static Viewports activeRenderer;

    public static void clear() {
        meshes.clear();
        if (activeRenderer != null) activeRenderer.clearTargets();
        faceCount = 0;
        generation++;
    }

    @SubscribeEvent public static void register(RegisterPictureInPictureRenderersEvent event) {
        event.register(Scene.class, Viewports::new);
    }

    private record Scene(int viewport, ScreenRectangle area, Camera camera, List<Tile> tiles, long generation) implements PictureInPictureRenderState {
        @Override public int x0() { return area.left(); }
        @Override public int y0() { return area.top(); }
        @Override public int x1() { return area.right(); }
        @Override public int y1() { return area.bottom(); }
        @Override public float scale() { return camera.scale(); }
        @Override public ScreenRectangle scissorArea() { return area; }
        @Override public ScreenRectangle bounds() { return area; }
    }

    public static void draw(GuiGraphicsExtractor gui, int viewport, Camera camera, List<Tile> tiles) {
        var mc = Minecraft.getInstance();
        if (tiles.isEmpty() || mc.level == null) return;
        var current = mc.getModelManager().getBlockStateModelSet();
        if (current != modelSet) { clear(); modelSet = current; }
        var area = gui.peekScissorStack();
        if (area == null || area.width() < 1 || area.height() < 1) return;
        gui.submitPictureInPictureRenderState(new Scene(viewport,area,camera,List.copyOf(tiles),generation));
    }

    // Each catalogue card must own its texture until the GUI has drawn all cards.
    private static final class Viewports extends Renderer {
        private final Map<Integer,Renderer> targets = new java.util.HashMap<>();
        Viewports() { activeRenderer = this; }
        @Override public void prepare(Scene scene, GuiRenderState gui, FeatureRenderDispatcher dispatcher, int guiScale) {
            var target = targets.computeIfAbsent(scene.viewport(), k -> new Renderer());
            target.prepare(scene,gui,dispatcher,guiScale);
        }
        void clearTargets() {
            targets.values().forEach(Renderer::close);
            targets.clear();
        }
        @Override public void close() {
            clearTargets();
            if (activeRenderer == this) activeRenderer = null;
            super.close();
        }
    }

    private static class Renderer extends PictureInPictureRenderer<Scene> {
        private Scene previous;
        @Override public Class<Scene> getRenderStateClass() { return Scene.class; }
        @Override protected String getTextureLabel() { return "Endless homestead"; }
        @Override protected float getTranslateY(int height, int guiScale) { return height * 0.5f; }
        @Override protected boolean textureIsReadyToBlit(Scene state) { return state.equals(previous); }

        @Override protected void renderToTexture(Scene scene, PoseStack pose, SubmitNodeCollector collector) {
            previous = scene;
            var c = scene.camera();
            pose.translate((c.screenX() - (scene.x0() + scene.x1()) * .5f) / c.scale(),
                    (c.screenY() - (scene.y0() + scene.y1()) * .5f) / c.scale(), 0);
            pose.scale(1,-1,-1);
            pose.rotateDegrees(Axis.XP,c.pitch());
            pose.rotateDegrees(Axis.YP,c.yaw());
            var camera = new CameraRenderState();
            for (var tile : scene.tiles()) {
                if (tile.model() == null) continue;
                pose.pushPose();
                pose.translate(tile.dx()*16,0,tile.dz()*16);
                pose.rotateDegrees(Axis.YP,-90f * tile.rotation());
                pose.translate(-8,-1-tile.model().floorY(),-8);
                var mesh = mesh(tile.model());
                mesh.layers.forEach((layer,faces) -> {
                    RenderType type = switch (layer) {
                        case SOLID -> RenderTypes.solidMovingBlock();
                        case CUTOUT -> RenderTypes.cutoutMovingBlock();
                        case TRANSLUCENT -> RenderTypes.translucentMovingBlock();
                    };
                    collector.submitCustomGeometry(pose,type,(matrix,vertices) -> {
                        for (var face : faces) face.emit(matrix,vertices);
                    });
                });
                var dispatcher = Minecraft.getInstance().getBlockEntityRenderDispatcher();
                for (var special : mesh.specials) {
                    pose.pushPose();
                    var p = special.position();
                    pose.translate(p.getX(),p.getY(),p.getZ());
                    dispatcher.submit(special.state(),pose,collector,camera);
                    pose.popPose();
                }
                pose.popPose();
            }
        }
    }

    private static Mesh mesh(RoomModel model) {
        var found = meshes.get(model);
        if (found != null) return found;
        var mc = Minecraft.getInstance();
        var manager = mc.getModelManager();
        var view = new RoomView(model,mc.level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS).value());
        var mesh = new Mesh();
        var blocks = new ModelBlockRenderer(true,true,mc.getBlockColors());
        var fluids = new FluidRenderer(manager.getFluidStateModelSet());
        for (int y = model.minY(); y < model.maxY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var state = model.state(x,y,z);
            if (state.isAir()) continue;
            var pos = new BlockPos(x,y,z);
            if (state.getRenderShape() == RenderShape.MODEL) {
                blocks.tesselateBlock((vx,vy,vz,quad,instance) -> {
                    var lighting = new QuadInstance();
                    lighting.setColor(instance.getColor());
                    for (int i = 0; i < 4; i++) lighting.setBrightness(i,instance.getBrightness(i));
                    mesh.add(quad.materialInfo().layer(),vx,vy,vz,quad,lighting);
                },x,y,z,view,pos,state,manager.getBlockStateModelSet().get(state),state.getSeed(pos));
            }
            if (!state.getFluidState().isEmpty()) {
                int sectionY = y & ~15;
                fluids.tesselate(view,pos,(layer,vx,vy,vz,quad,color,brightness,light) -> {
                    var lighting = new QuadInstance();
                    lighting.setColor(color);
                    lighting.setBrightness((short)brightness);
                    mesh.add(layer,vx,vy+sectionY,vz,quad,lighting);
                },state,state.getFluidState());
            }
            var block = state.getBlock();
            if (block instanceof EntityBlock factory && (block instanceof AbstractChestBlock<?> || block instanceof SignBlock
                    || block instanceof ShulkerBoxBlock || block instanceof BannerBlock || block instanceof EnchantingTableBlock)) {
                var entity = factory.newBlockEntity(pos,state);
                if (entity != null) {
                    entity.setLevel(mc.level);
                    BlockEntityRenderer<BlockEntity,BlockEntityRenderState> renderer = mc.getBlockEntityRenderDispatcher().getRenderer(entity);
                    if (renderer != null) {
                        var renderState = renderer.createRenderState();
                        renderer.extractRenderState(entity,renderState,0,Vec3.atCenterOf(pos),null);
                        renderState.lightCoords = 15728880;
                        mesh.specials.add(new Special(pos,renderState));
                    }
                }
            }
        }
        while (!meshes.isEmpty() && (meshes.size() >= 96 || faceCount + mesh.size > 350_000)) {
            var oldest = meshes.entrySet().iterator();
            faceCount -= oldest.next().getValue().size;
            oldest.remove();
        }
        meshes.put(model,mesh);
        faceCount += mesh.size;
        return mesh;
    }

    private record RoomView(RoomModel model, Biome biome) implements BlockAndTintGetter {
        @Override public BlockState getBlockState(BlockPos pos) { return model.state(pos.getX(),pos.getY(),pos.getZ()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getMinY() { return 0; }
        @Override public int getHeight() { return model.height(); }
        @Override public int getBrightness(LightLayer layer, BlockPos pos) { return 15; }
        @Override public int getRawBrightness(BlockPos pos, int darkness) { return 15; }
        @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return resolver.getColor(biome,pos.getX(),pos.getZ()); }
        @Override public LevelLightEngine getLightEngine() { return LevelLightEngine.EMPTY; }
        @Override public CardinalLighting cardinalLighting() { return CardinalLighting.DEFAULT; }
    }
    private HomeSceneRenderer() {}
}
