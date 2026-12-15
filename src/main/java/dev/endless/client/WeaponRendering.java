package dev.endless.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.serialization.MapCodec;
import dev.endless.player.Arcana;
import dev.endless.player.ArsenalItems;
import dev.endless.player.SpellCasting;
import dev.endless.player.ReturningBladeProjectile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperty;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.jspecify.annotations.Nullable;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class WeaponRendering {
    private WeaponRendering() {}

    @SubscribeEvent public static void registerProperties(RegisterEvent event) {
        event.register(ClientRegistries.CONDITIONAL_ITEM_MODEL_PROPERTY_TYPE,
                Identifier.parse("endless:blade_in_flight"), () -> BladeInFlight.CODEC);
    }

    private record BladeInFlight() implements ConditionalItemModelProperty {
        private static final MapCodec<BladeInFlight> CODEC = MapCodec.unit(new BladeInFlight());
        @Override public MapCodec<BladeInFlight> type() { return CODEC; }
        @Override public boolean get(ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity owner,
                                     int seed, ItemDisplayContext context) {
            if (!(owner instanceof Player player)) return false;
            if (!context.firstPerson() && context != ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    && context != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) return false;
            return context.leftHand() == (player.getMainArm() == HumanoidArm.LEFT)
                    && ReturningBladeProjectile.isThrownFromSelectedSlot(player);
        }
    }

    @SubscribeEvent public static void registerHandTransforms(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            @Override public HumanoidModel.@Nullable ArmPose getArmPose(LivingEntity owner, InteractionHand hand, ItemStack stack) {
                return hand == InteractionHand.MAIN_HAND && owner.getOffhandItem().isEmpty()
                        ? HumanoidModel.ArmPose.CROSSBOW_HOLD : null;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, PlayerRenderState state, HumanoidArm arm,
                    ItemStack stack, float partialTick, float equip, float swing) {
                var player = Minecraft.getInstance().player;
                if (player == null || arm != player.getMainArm()) return false;
                float remaining = player.getCooldowns().getCooldownPercent(stack,partialTick);
                float kick = Math.max(0,1 - (1-remaining)*Arcana.CANNON_COOLDOWN/6f);
                if (kick > 0) {
                    pose.translate(0,.045f*kick,.13f*kick);
                    pose.rotateDegrees(Axis.XP,6f*kick);
                }
                return false;
            }
        }, ArsenalItems.CANNON.get());
        event.registerItem(new IClientItemExtensions() {
            @Override public HumanoidModel.@Nullable ArmPose getArmPose(LivingEntity owner, InteractionHand hand, ItemStack stack) {
                return owner.isUsingItem() && owner.getUsedItemHand() == hand && SpellCasting.isChannel(stack)
                        ? HumanoidModel.ArmPose.BLOCK : null;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, PlayerRenderState state, HumanoidArm arm,
                    ItemStack stack, float partialTick, float equip, float swing) {
                var avatar = state.avatarRenderState;
                if (avatar == null || !avatar.isUsingItem || !SpellCasting.isChannel(stack)
                        || (arm == avatar.mainArm) != (avatar.useItemHand == InteractionHand.MAIN_HAND)) return false;
                float elapsed = SpellCasting.CHANNEL_TICKS - state.firstPersonHandsAndItems.useItemRemainingTicks + partialTick;
                float t = Math.clamp(elapsed / 5f, 0f, 1f);
                float lift = t*t*(3-2*t);
                float sign = arm == HumanoidArm.RIGHT ? 1 : -1;
                float pulse = (float)Math.sin(elapsed*.31f) * lift;
                pose.translate(sign*(.56f-.11f*lift), -.52f+.105f*lift+.012f*pulse-.6f*equip, -.72f-.12f*lift);
                pose.rotateDegrees(Axis.XP, -12*lift+1.5f*pulse);
                pose.rotateDegrees(Axis.ZP, sign*(-9*lift+1.2f*pulse));
                return true;
            }
        }, ArsenalItems.ARCANE_STAFF.get(), ArsenalItems.STAFF.get(), ArsenalItems.STORM_WAND.get(), ArsenalItems.STONE.get());
    }
}
