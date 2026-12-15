package dev.endless.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.endless.player.SpellFlight;
import dev.endless.player.StaffSpells.Skill;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.joml.Matrix4fc;

/** World-space spell meshes. Local -Z follows the wake, with its length limited by distance travelled. */
@EventBusSubscriber(modid="endless", value=Dist.CLIENT)
public final class SpellFlightRenderer extends EntityRenderer<SpellFlight, SpellFlightRenderer.State> {
    private static final float TAU = (float)(Math.PI*2);
    static final class State extends EntityRenderState {
        Skill skill;
        Vec3 forward, right, up;
        float distance, hand;
    }

    private SpellFlightRenderer(EntityRendererProvider.Context context) { super(context); }

    @SubscribeEvent public static void register(RegisterEvent event) {
        EntityRendererProvider<SpellFlight> provider = SpellFlightRenderer::new;
        event.register(ClientRegistries.ENTITY_RENDERER, SpellFlight.ID, () -> provider);
    }

    @Override public State createRenderState() { return new State(); }
    @Override protected AABB getBoundingBoxForCulling(SpellFlight shot, float partial) {
        return shot.getBoundingBox().expandTowards(shot.getDeltaMovement().normalize().scale(-4)).inflate(.55);
    }

    @Override public void extractRenderState(SpellFlight shot, State s, float partial) {
        super.extractRenderState(shot,s,partial);
        s.skill = shot.skill();
        s.forward = shot.getDeltaMovement().normalize();
        s.right = Math.abs(s.forward.y) > .9999 ? new Vec3(1,0,0) : new Vec3(-s.forward.z,0,s.forward.x).normalize();
        s.up = s.right.cross(s.forward);
        s.distance = (float)shot.origin().distanceTo(new Vec3(s.x,s.y,s.z));
        s.hand = shot.getOwner() instanceof Player player && player.getMainArm() == HumanoidArm.LEFT ? -1 : 1;
    }

    @Override public void submit(State s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (s.distance < .35f || s.forward.lengthSqr() < .5) return;
        if (s.skill == Skill.SPARK) {
            StarMissile.submit(s, pose, collector, camera);
            return;
        }
        // Sort translucent layers together so an outer shell never hides the inner mesh.
        collector.submitCustomGeometry(pose, RenderTypes.debugQuads(), (matrix, vertices) -> {
            var mesh = new Mesh(s,matrix.pose(),vertices);
            if (s.skill == Skill.VINES) mesh.vines();
            else mesh.fireball();
        });
    }

    private static final class Mesh {
        private final State s;
        private final Matrix4fc pose;
        private final VertexConsumer out;
        private final float spin, length, base;
        Mesh(State s, Matrix4fc pose, VertexConsumer out) {
            this.s=s;
            this.pose=pose;
            this.out=out;
            spin = s.ageInTicks*.32f;
            length = Math.min(s.distance-.32f, s.skill==Skill.FIREBALL ? 2.25f : 3.8f);
            base = s.skill==Skill.FIREBALL ? -Math.min(length,.25f) : 0f;
        }

        private void point(float z, float radius, float angle, int color) {
            // Leave the wand to one side of the reticle, converging onto the server ray.
            float near = Math.max(0,1-(s.distance+z)/6);
            radius *= Math.clamp((s.distance+z)*.65f, .18f, 1f);
            float x = (float)Math.cos(angle)*radius + s.hand*.43f*near*near;
            float y = (float)Math.sin(angle)*radius - .24f*near*near;
            out.addVertex(pose,
                    (float)(s.right.x*x+s.up.x*y+s.forward.x*z),
                    (float)(s.up.y*y+s.forward.y*z),
                    (float)(s.right.z*x+s.up.z*y+s.forward.z*z)).setColor(color);
        }
        private void shell(int sides, float z1, float r1, int c1, float z2, float r2, int c2) {
            for (int i=0;i<sides;i++) {
                float a=spin+TAU*i/sides, b=spin+TAU*(i+1)/sides;
                point(z1,r1,a,c1);
                point(z1,r1,b,c1);
                point(z2,r2,b,c2);
                point(z2,r2,a,c2);
            }
        }
        private void fireball() {
            shell(9,0,0,0xffffec96,-.17f,.2f,0xffffa21d);
            shell(9,-.17f,.2f,0xffffa21d,-.36f,.17f,0xffe8470e);
            shell(9,-.36f,.17f,0xffe8470e,-.48f,0,0xffffd553);
            for (int i=0;i<6;i++)
                ribbon(i*TAU/6,.19f,.075f,-.35f,.16f,length*(.7f+.28f*(float)Math.sin(i*4+spin)),0xffffc837,0x00ff2504);
            int bloom=0x36ff8025, core=0xfaffee86;
            float radius=.29f;
            shell(10,.045f,0,0x60ffb527,base,radius,bloom);
            if (length <= -base) return;
            shell(10,base,radius,bloom,-length,0,0);
            shell(8,base,.068f,core,-length,0,core & 0xffffff);
            for(int i=0;i<3;i++) ribbon(spin+i*TAU/3,radius*.73f,.028f,3.6f,.13f,length,core,core & 0xffffff);
        }
        // A tapered helix, evaluated continuously between ticks instead of storing particle history.
        private void ribbon(float angle, float radius, float endRadius, float twist, float width, float span,
                            int startColor, int endColor) {
            for(int i=0;i<14;i++) {
                float t=i/14f, u=(i+1)/14f;
                edge(t,angle,radius,endRadius,twist,width,span,startColor,endColor);
                edge(t,angle,radius,endRadius,twist,-width,span,startColor,endColor);
                edge(u,angle,radius,endRadius,twist,-width,span,startColor,endColor);
                edge(u,angle,radius,endRadius,twist,width,span,startColor,endColor);
            }
        }
        private void edge(float t,float angle,float radius,float endRadius,float twist,float width,
                          float span,int c1,int c2) {
            float a=angle+t*twist+(1-t)*width;
            float r=radius+(endRadius-radius)*t;
            point(base*(1-t)-span*t,r,a,net.minecraft.util.ARGB.srgbLerp(t,c1,c2));
        }
        private void vines() {
            shell(6,0,0,0xffedffa3,-.38f,.125f,0xff75c636);
            shell(6,-.38f,.125f,0xff498b32,-length,.01f,0x0035681d);
            for(int strand=0;strand<3;strand++) {
                float phase=spin+strand*TAU/3;
                ribbon(phase,.1f,.17f,9,.48f,length,0xffccfa54,0x50236428);
                for(int i=1;i<=4;i++) {
                    float t=i*.19f, z=-length*t, a=phase+9*t;
                    point(z,.115f,a-.33f,0xff246333);
                    point(z+.13f,.26f,a,0xffd0ff66);
                    point(z,.115f,a+.33f,0xff91d529);
                    point(z-.12f,.09f,a,0xff468535);
                }
            }
        }
    }
}
