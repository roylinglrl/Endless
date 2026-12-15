package dev.combatoverhaul.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.combatoverhaul.WeaponFamily;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class WeaponArms {
    private static final float UPPER = .53f, FOREARM = .49f, PIXEL = .046f;
    private static final ArmSkin[] SKINS = new ArmSkin[8];

    static {
        for (int i = 0; i < SKINS.length; i++) {
            SKINS[i] = new ArmSkin((i & 1) != 0, (i & 2) != 0, (i & 4) != 0);
        }
    }

    private WeaponArms() {}

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState avatar,
            WeaponFamily family, ItemStack item, int mainSide, boolean freeOffhand, Matrix4fc model) {
        boolean twoHanded = family == WeaponFamily.POLEARM || family == WeaponFamily.GREATSWORD;
        var face = model.transformDirection(0, 0, 1, new Vector3f());
        var shaft = new Vector3f(1, 1, 0);
        if (family == WeaponFamily.POLEARM) shaft.x = item.is(Items.TRIDENT) ? 0 : -1;
        model.transformDirection(shaft);
        if (face.lengthSquared() < 1e-8f || shaft.lengthSquared() < 1e-8f) return;
        face.normalize();
        shaft.normalize();
        arm(pose, collector, light, avatar, mainSide, mainSide, grip(model, family, item, false), face, shaft);
        if (twoHanded && freeOffhand)
            arm(pose, collector, light, avatar, mainSide, -mainSide, grip(model, family, item, true), face, shaft);
    }

    // Points on the actual handle in untransformed model space. Generated sprites
    // use x = texture u and y = 1 - texture v. The trident has a native 3D shaft.
    public static Vector3f grip(Matrix4fc model, WeaponFamily family, ItemStack item, boolean support) {
        if (item.is(Items.TRIDENT))
            return model.transformPosition(0, support ? .63f : 1.05f, 0, new Vector3f());
        if (family == WeaponFamily.POLEARM) {
            float x = support ? .44f : .65f;
            return model.transformPosition(x, 1 - x, .5f, new Vector3f());
        }
        float x = switch (family) {
            case GREATSWORD -> support ? .105f : .30f;
            case AXE, HAMMER -> .25f;
            default -> .212f;
        };
        return model.transformPosition(x, x, .5f, new Vector3f());
    }

    private static void arm(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState avatar,
            int mainSide, int side, Vector3f palm, Vector3f bladeNormal, Vector3f shaft) {
        // All joints use the space of the vanilla equipped-item pivot.
        var shoulder = new Vector3f(side * .38f - mainSide * .56f, -.10f, .64f);
        var reach = new Vector3f(palm).sub(shoulder);
        float distance = Math.max(.001f, reach.length());
        reach.div(distance);
        // Let the shoulder follow the last few centimetres of an extended swing.
        float span = Math.clamp(distance, UPPER - FOREARM + .005f, UPPER + FOREARM - .015f);
        shoulder.set(palm).fma(-span, reach);
        var outward = new Vector3f(side * .72f, -.94f, .16f);
        outward.fma(-outward.dot(reach), reach);
        if (outward.lengthSquared() < .0001f) outward.set(0, 0, 1).fma(-reach.z, reach);
        outward.normalize();
        float along = (span * span + UPPER * UPPER - FOREARM * FOREARM) / (2 * span);
        float bend = (float) Math.sqrt(Math.max(0, UPPER * UPPER - along * along));
        var elbow = new Vector3f(shoulder).fma(along, reach).fma(bend, outward);
        var upper = new Vector3f(elbow).sub(shoulder).normalize();
        var forearm = new Vector3f(palm).sub(elbow).normalize();
        // Flex the wrist towards a transverse grip, without snapping it around when
        // the hilt passes parallel to the arm during a thrust or a direction change.
        var hand = new Vector3f(forearm).fma(-.58f * forearm.dot(shaft), shaft).normalize();
        var wrist = new Vector3f(palm).fma(-.115f, hand);
        forearm.set(wrist).sub(elbow).normalize();
        var upperRotation = orientation(upper, bladeNormal, 0);
        var lowerRotation = orientation(forearm, bladeNormal, .38f);
        var handRotation = orientation(hand, bladeNormal, .80f);
        var elbowRotation = new Quaternionf(upperRotation).slerp(lowerRotation, .5f);
        var wristRotation = new Quaternionf(lowerRotation).slerp(handRotation, .5f);
        var fingertips = new Vector3f(palm).fma(.064f, hand);
        Matrix4f[] rings = {ring(shoulder, upperRotation), ring(elbow, elbowRotation),
                ring(wrist, wristRotation), ring(fingertips, handRotation)};

        int skin = (side < 0 ? 1 : 0) | (avatar.skin.model() == PlayerModelType.SLIM ? 2 : 0);
        boolean sleeve = side > 0 ? avatar.showRightSleeve : avatar.showLeftSleeve;
        collector.submitCustomGeometry(pose, RenderTypes.entityTranslucent(avatar.skin.body().texturePath()), (parent, vertices) -> {
            SKINS[skin].render(parent, vertices, rings, light);
            if (sleeve) SKINS[skin | 4].render(parent, vertices, rings, light);
        });
    }

    private static Matrix4f ring(Vector3f origin, Quaternionf rotation) {
        return new Matrix4f().translation(origin).rotate(rotation).scale(PIXEL);
    }

    private static Quaternionf orientation(Vector3f y, Vector3f bladeNormal, float twist) {
        var x = new Vector3f(-1, 0, 0).fma(y.x, y);
        if (x.lengthSquared() < .001f) x.set(0, 0, 1).fma(-y.z, y);
        x.normalize();
        var z = x.cross(y, new Vector3f());
        var basis = new Matrix3f().setColumn(0, x).setColumn(1, y).setColumn(2, z);
        return new Quaternionf().setFromNormalized(basis).rotateY(-twist * bladeNormal.dot(z));
    }

    // Split vanilla skin UVs at the elbow and wrist. Adjacent sections share one
    // ring, including on the sleeve, so a bent joint has no gap or overlapping caps.
    private record SkinVertex(int ring, float x, float y, float z, float u, float v) {
        SkinVertex(ModelPart.Vertex vertex, boolean fingertip) {
            this(fingertip ? 3 : 0, vertex.x(), vertex.y() - (fingertip ? 12 : 0),
                    vertex.z(), vertex.u(), vertex.v());
        }
        SkinVertex joint(int ring, float t, SkinVertex other) {
            return new SkinVertex(ring, x, 0, z, u + t * (other.u - u), v + t * (other.v - v));
        }
    }

    private static final class ArmSkin {
        final List<SkinVertex[]> faces = new ArrayList<>(14);

        ArmSkin(boolean left, boolean slim, boolean sleeve) {
            int width = slim ? 3 : 4;
            int u = left ? (sleeve ? 48 : 32) : 40;
            int v = left ? 48 : (sleeve ? 32 : 16);
            float grow = sleeve ? .25f : 0;
            var cube = new ModelPart.Cube(u, v, -width * .5f, 0, -2, width, 12, 4,
                    grow, grow, grow, false, 64, 64, EnumSet.allOf(Direction.class));
            for (var polygon : cube.polygons) {
                var corners = new SkinVertex[4];
                for (int i = 0; i < 4; i++) {
                    var vertex = polygon.vertices()[i];
                    corners[i] = new SkinVertex(vertex, vertex.y() > 6);
                }
                if (polygon.normal().y() != 0) {
                    faces.add(corners);
                } else {
                    var a = corners[0].joint(1, .5f, corners[3]);
                    var b = corners[1].joint(1, .5f, corners[2]);
                    var c = corners[0].joint(2, .78f, corners[3]);
                    var d = corners[1].joint(2, .78f, corners[2]);
                    faces.add(new SkinVertex[]{corners[0], corners[1], b, a});
                    faces.add(new SkinVertex[]{a, b, d, c});
                    faces.add(new SkinVertex[]{c, d, corners[2], corners[3]});
                }
            }
        }

        void render(PoseStack.Pose parent, VertexConsumer buffer, Matrix4f[] rings, int light) {
            var p = new Vector3f[]{new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
            var normal = new Vector3f();
            var edge = new Vector3f();
            for (var quad : faces) {
                for (int i = 0; i < 4; i++) {
                    var vertex = quad[i];
                    rings[vertex.ring].transformPosition(vertex.x, vertex.y, vertex.z, p[i]);
                    parent.pose().transformPosition(p[i]);
                }
                p[1].sub(p[0], normal).cross(p[3].sub(p[0], edge)).normalize();
                for (int i = 0; i < 4; i++) {
                    buffer.addVertex(p[i].x, p[i].y, p[i].z, -1, quad[i].u, quad[i].v,
                            OverlayTexture.NO_OVERLAY, light, normal.x, normal.y, normal.z);
                }
            }
        }
    }
}
