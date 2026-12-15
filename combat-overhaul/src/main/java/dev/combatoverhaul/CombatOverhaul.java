package dev.combatoverhaul;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;

@Mod("combat_overhaul")
@EventBusSubscriber(modid="combat_overhaul")
public final class CombatOverhaul {
    private static final Identifier REACH = Identifier.parse("combat_overhaul:weapon_reach");
    private static final Identifier SWEEP = Identifier.parse("combat_overhaul:greatsword_sweep");

    @SubscribeEvent public static void attributes(ItemAttributeModifierEvent event) {
        var stack = event.getItemStack();
        var family = WeaponFamily.of(stack);
        if (family == null) return;
        if (family.reachBonus != 0 && !stack.has(DataComponents.ATTACK_RANGE)
                && event.getModifiers().stream().noneMatch(m -> m.attribute().equals(Attributes.ENTITY_INTERACTION_RANGE) && m.slot().test(EquipmentSlot.MAINHAND)))
            event.addModifier(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(REACH, family.reachBonus,
                    AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        if (family == WeaponFamily.GREATSWORD && event.getModifiers().stream().noneMatch(m -> m.attribute().equals(Attributes.SWEEPING_DAMAGE_RATIO) && m.slot().test(EquipmentSlot.MAINHAND)))
            event.addModifier(Attributes.SWEEPING_DAMAGE_RATIO, new AttributeModifier(SWEEP, .65,
                    AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
    }

    @SubscribeEvent public static void sweep(SweepAttackEvent event) {
        var player = event.getEntity();
        var family = WeaponFamily.of(player.getMainHandItem());
        if (family != null) event.setSweeping(family == WeaponFamily.GREATSWORD && player.getAttackStrengthScale(.5f) >= .55f);
    }

    private static boolean directHit(DamageSource source, WeaponFamily family) {
        return source.getDirectEntity() instanceof ServerPlayer player && source.getEntity() == player
                && (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MACE_SMASH))
                && WeaponFamily.of(player.getMainHandItem()) == family;
    }

    @SubscribeEvent public static void armorPiercing(LivingIncomingDamageEvent event) {
        if (directHit(event.getSource(), WeaponFamily.AXE))
            event.addReductionModifier(DamageContainer.Reduction.ARMOR, (damage, reduction) -> reduction * .5f);
    }

    @SubscribeEvent public static void hammerImpact(LivingDamageEvent.Post event) {
        if (event.getHealthDamage() > 0 && directHit(event.getSource(), WeaponFamily.HAMMER)
                && ((ServerPlayer)event.getSource().getDirectEntity()).getAttackStrengthScale(.5f) >= .65f)
            event.getEntity().addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 26, 2), event.getSource().getDirectEntity());
    }
}
