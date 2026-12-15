package dev.endless.mixin;

import com.google.common.collect.Multimap;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.endless.player.RolledAttributeTooltips;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.AttributeUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AttributeUtil.class, remap = false)
abstract class RolledAttributeTooltip {
    // NeoForge's skip event can only hide an ID across every attribute. Armor and toughness can share an ID.
    @WrapOperation(method = "applyModifierTooltips", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/util/AttributeUtil;getSortedModifiers(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlotGroup;)Lcom/google/common/collect/Multimap;"))
    private static Multimap<Holder<Attribute>, AttributeModifier> endless$omitDisplayedStats(ItemStack stack, EquipmentSlotGroup group,
            Operation<Multimap<Holder<Attribute>, AttributeModifier>> original) {
        var shown = original.call(stack, group);
        RolledAttributeTooltips.omitDisplayedStats(stack, group, shown);
        return shown;
    }
}
