package dev.endless.client;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;

public final class RoundCricketModel extends EntityModel<RoundCricketRenderer.State> {
    private final ModelPart body = root().getChild("body");
    private final ModelPart drool = body.getChild("drool");
    private final Side left = new Side(body, "left");
    private final Side right = new Side(body, "right");

    public RoundCricketModel() {
        super(createLayer().bakeRoot());
    }

    private static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition body = mesh.getRoot().addOrReplaceChild("body", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-6, -4, -6, 12, 8, 12)
                .texOffs(0, 20).addBox(-5, -6, -5, 10, 2, 10)
                .texOffs(0, 32).addBox(-5, 4, -5, 10, 2, 10)
                .texOffs(0, 44).addBox(-3, -7, -3, 6, 1, 6)
                .texOffs(24, 44).addBox(-3, 6, -3, 6, 1, 6)
                .texOffs(0, 51).addBox(-5, -4, -7, 10, 8, 1)
                .texOffs(22, 51).addBox(-5, -4, 6, 10, 8, 1)
                .texOffs(44, 22).addBox(-7, -3, -4, 1, 6, 8)
                .texOffs(44, 22).addBox(6, -3, -4, 1, 6, 8), PartPose.offset(0, 16, 0));
        body.addOrReplaceChild("drool", box(58, 0, -0.5F, 0, -1, 1, 4, 1), PartPose.offset(0.5F, 1, -7));
        addSide(body, "left", 1);
        addSide(body, "right", -1);
        return LayerDefinition.create(mesh, 64, 64);
    }

    private static CubeListBuilder box(int u, int v, float x, float y, float z, int w, int h, int d) {
        return CubeListBuilder.create().texOffs(u, v).addBox(x, y, z, w, h, d);
    }

    private static void addSide(PartDefinition body, String name, int sign) {
        PartDefinition antenna = body.addOrReplaceChild(name + "_antenna",
                box(48, 0, -0.5F, -4, -0.5F, 1, 4, 1), PartPose.offset(sign * 2, -6, -4));
        antenna.addOrReplaceChild("tip", box(53, 0, -0.5F, -5, -0.5F, 1, 5, 1), PartPose.offset(0, -3.7F, 0));
        body.addOrReplaceChild(name + "_grub", box(48, 51, sign < 0 ? -2 : 0, -0.5F, -0.5F, 2, 1, 1),
                PartPose.offset(sign * 6.9F, 0.3F, -3.2F));
        body.addOrReplaceChild(name + "_front", box(48, 8, -0.5F, 0, -0.5F, 1, 3, 1),
                PartPose.offset(sign * 3.6F, 5, -4));
        body.addOrReplaceChild(name + "_middle", box(48, 8, -0.5F, 0, -0.5F, 1, 3, 1),
                PartPose.offset(sign * 4.4F, 5, -0.6F));
        PartDefinition thigh = body.addOrReplaceChild(name + "_thigh",
                box(48, 13, -1, -1, -0.5F, 2, 2, 5), PartPose.offset(sign * 7.6F, 2.1F, -1.7F));
        thigh.addOrReplaceChild("shin", box(44, 39, -0.5F, -0.5F, -0.5F, 1, 10, 1),
                PartPose.offset(0, 0, 4));
    }

    @Override public void setupAnim(RoundCricketRenderer.State state) {
        super.setupAnim(state);
        float t = state.ageInTicks + state.phase;
        float air = Math.clamp(state.airTicks / 2, 0, 1);
        float land = sin(Math.clamp(state.landingTicks / 5, 0, 1) * (float)Math.PI);
        float bite = sin(state.swing * (float)Math.PI);
        float recoil = state.hurt * state.hurt;
        float stride = Math.min(1, state.walkAnimationSpeed * 2) * (1 - air);
        float step = sin(state.walkAnimationPos * 2.4F) * stride;
        float breath = sin(t * 0.18F);
        float pitch = air * Math.clamp(0.44F - state.airTicks * 0.09F, -0.32F, 0.32F);
        body.y += 0.48F * land - 0.13F * breath - Math.abs(step) * 0.38F;
        body.z += recoil - 1.35F * bite;
        body.yScale = 1 + breath * 0.019F - 0.08F * land;
        body.xRot = pitch - 0.14F * bite + recoil * 0.21F;
        body.zRot = step * 0.06F + recoil * 0.16F;
        drool.xRot = 0.03F + 0.05F * sin(t * 0.25F) + 0.17F * air;
        drool.yScale = 0.94F + 0.13F * sin(t * 0.21F) + bite * 0.31F;
        left.pose(1, t, step, air, land, bite);
        right.pose(-1, t + 2.3F, -step, air, land, bite);
    }

    private static float sin(float angle) { return (float)Math.sin(angle); }

    private static final class Side {
        private final ModelPart antenna, tip, grub, front, middle, thigh, shin;

        Side(ModelPart body, String name) {
            antenna = body.getChild(name + "_antenna");
            tip = antenna.getChild("tip");
            grub = body.getChild(name + "_grub");
            front = body.getChild(name + "_front");
            middle = body.getChild(name + "_middle");
            thigh = body.getChild(name + "_thigh");
            shin = thigh.getChild("shin");
        }

        void pose(int sign, float t, float step, float air, float land, float bite) {
            antenna.zRot = sign * (0.15F + 0.07F * sin(t * 0.31F));
            antenna.xRot = 0.08F + 0.1F * sin(t * 0.25F) - 0.95F * air + 0.28F * land;
            tip.xRot = 1.06F + 0.12F * sin(t * 0.42F) - 0.38F * air + 0.21F * bite;
            tip.zRot = sign * 0.45F;
            grub.zRot = sign * (0.26F + 0.22F * sin(t * 0.52F));
            front.xRot = -0.15F + 0.62F * step - 0.82F * air - 0.42F * bite;
            middle.xRot = 0.08F - 0.62F * step - 0.56F * air;
            thigh.xRot = 0.79F + 0.18F * step - 0.94F * air + 0.24F * land;
            // Set the lower leg in body space, compensating for its rotating parent.
            shin.xRot = 0.40F - 0.25F * step + 0.82F * air + 0.18F * land - thigh.xRot;
        }
    }
}
