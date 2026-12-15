package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.combatoverhaul.client.WeaponSwing;
import dev.combatoverhaul.client.WeaponArms;
import dev.combatoverhaul.client.WeaponMotion;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import dev.combatoverhaul.WeaponFamily;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class WeaponSwingRenderer {
    @Unique private final PoseStack combat_overhaul$weaponPose = new PoseStack();
    @Unique private final PoseStack combat_overhaul$modelPose = new PoseStack();

    @WrapOperation(method="submitArmWithItem", at=@At(value="INVOKE", ordinal=1,
            target="Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyItemSwingAnimation(Lnet/minecraft/world/InteractionHand;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/LivingEntity$SwingDescription;ILnet/minecraft/world/entity/HumanoidArm;)V"))
    private void combat_overhaul$weaponSwing(FirstPersonHandsAndItemsRenderer renderer, InteractionHand hand, float attack,
            PoseStack stack, LivingEntity.SwingDescription swing, int sign, HumanoidArm arm, Operation<Void> original,
            @Local(argsOnly=true) ItemStack item, @Local(argsOnly=true) PlayerRenderState player,
            @Local(argsOnly=true) FirstPersonHandsAndItemsRenderState hands, @Local(argsOnly=true) SubmitNodeCollector collector,
            @Local(argsOnly=true) int light, @Local(argsOnly=true, ordinal=0) float partialTick) {
        var family = hand == InteractionHand.MAIN_HAND ? WeaponFamily.of(item) : null;
        if (family == null) {
            original.call(renderer, hand, attack, stack, swing, sign, arm);
            return;
        }
        var weapon = combat_overhaul$weaponPose;
        weapon.pushPose();
        try {
            boolean animated = (swing == null || swing.hand() == hand) && WeaponSwing.draw(weapon, item, swing, attack, sign, partialTick);
            if (animated || swing == null || swing.hand() != hand || attack == 0) {
                if (!animated) WeaponSwing.guard(weapon, family, sign, partialTick);
                var motion = weapon.last().pose();
                if (!hands.mainHandRenderState.isEmpty()) {
                    var model = combat_overhaul$modelPose;
                    model.setIdentity();
                    var layer = ((ItemGripLayer) hands.mainHandRenderState).combat_overhaul$firstLayer();
                    ((ItemGripTransform) layer).combat_overhaul$apply(model.last());
                    if (WeaponMotion.usesGrip(family)) {
                        var grip = WeaponArms.grip(model.last().pose(), family, item, false);
                        weapon.translate(-grip.x, -grip.y, -grip.z);
                    }
                    if (!player.avatarRenderState.isInvisible) {
                        weapon.pushPose();
                        weapon.mulPose(model.last().pose());
                        WeaponArms.submit(stack, collector, light, player.avatarRenderState, family, item,
                                sign, hands.offHandItem.isEmpty(), weapon.last().pose());
                        weapon.popPose();
                    }
                }
                stack.mulPose(motion);
                return;
            }
        } finally {
            weapon.popPose();
        }
        original.call(renderer, hand, attack, stack, swing, sign, arm);
    }

}
