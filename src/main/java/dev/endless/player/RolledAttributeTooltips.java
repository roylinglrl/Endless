package dev.endless.player;

import com.google.common.collect.Multimap;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;

public final class RolledAttributeTooltips {
    private RolledAttributeTooltips() {}

    public static void omitDisplayedStats(ItemStack stack, EquipmentSlotGroup group, Multimap<Holder<Attribute>, AttributeModifier> shown) {
        if (shown.isEmpty() || !stack.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT).shows(DataComponents.LORE)) return;
        var gemId = GemAttackDamage.modifierId(group.getSerializedName());
        shown.get(Attributes.ATTACK_DAMAGE).removeIf(mod -> mod.id().equals(gemId));
        if (!RolledGear.isRolled(stack) || stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().isEmpty()) return;
        var roll = RolledGear.read(stack);
        String slot = roll.getStringOr("slot", "");
        if (!slot.equals(group.getSerializedName())) return;
        var stats = roll.getCompoundOrEmpty("stats");
        var entries = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers()
                .stream().filter(e -> e.slot() == group && e.modifier().operation() == AttributeModifier.Operation.ADD_VALUE).toList();
        if (roll.getStringOr("group", "").equals("melee")) {
            omitBase(shown, entries, Attributes.ATTACK_DAMAGE, roll.getStringOr("damage_modifier", ""),
                    roll.getDoubleOr("weapon_damage", stats.getDoubleOr("damage_min", 0.0)) - 1);
            omitBase(shown, entries, Attributes.ATTACK_SPEED, roll.getStringOr("speed_modifier", ""),
                    stats.getDoubleOr("attack_speed", 0.0) - 4);
        }
        if (stats.contains("armor")) {
            omitBase(shown, entries, Attributes.ARMOR, roll.getStringOr("armor_modifier", ""), stats.getDoubleOr("armor", 0.0));
        }
        for (var entry : entries) {
            var id = entry.modifier().id();
            if (!id.getNamespace().equals("endless")) continue;
            String[] path = id.getPath().split("/");
            boolean affix = path.length == 3 && path[0].equals("gear_affix") && path[2].equals(slot)
                    && stats.contains(path[1]) && Math.abs(entry.modifier().amount() - stats.getDoubleOr(path[1], 0)) < 0.000001;
            boolean reinforcement = id.getPath().equals("forge_armor/" + slot) && entry.attribute().equals(Attributes.ARMOR)
                    && roll.getIntOr("upgrades", 0) > 0 && entry.modifier().amount() == roll.getIntOr("upgrades", 0);
            if (affix || reinforcement) shown.remove(entry.attribute(), entry.modifier());
        }
    }

    private static void omitBase(Multimap<Holder<Attribute>, AttributeModifier> shown, List<ItemAttributeModifiers.Entry> entries,
                                 Holder<Attribute> attribute, String savedId, double amount) {
        // Older rolls did not store an armor or speed modifier ID. Only remove a unique exact match.
        var matches = entries.stream().filter(e -> e.attribute().equals(attribute)
                && Math.abs(e.modifier().amount() - amount) < 0.000001
                && (savedId.isEmpty() || e.modifier().id().toString().equals(savedId))).toList();
        if (matches.size() == 1) shown.remove(attribute, matches.getFirst().modifier());
    }
}
