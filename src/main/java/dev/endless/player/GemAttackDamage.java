package dev.endless.player;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import org.jspecify.annotations.Nullable;

@EventBusSubscriber(modid = "endless")
public final class GemAttackDamage {
    private static final String STAT = "attack_damage";
    private static final String PROJECTILE_BONUS = "endless:shot_gem_attack";

    private GemAttackDamage() {}

    static Identifier modifierId(String slot) {
        return Identifier.fromNamespaceAndPath("endless", "gem_attack/" + slot);
    }

    @SubscribeEvent
    public static void attributes(ItemAttributeModifierEvent event) {
        var data = GemSockets.data(event.getItemStack());
        if (data == null) return;
        double amount = GemSockets.bonus(data, STAT);
        if (amount == 0) return;
        var slot = EquipmentSlot.CODEC.byName(data.getStringOr("slot", ""));
        if (slot != null) {
            event.addModifier(Attributes.ATTACK_DAMAGE, new AttributeModifier(modifierId(slot.getName()),
                    amount, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.bySlot(slot));
        }
    }

    public static double weaponAndArmor(@Nullable ItemStack weapon, LivingEntity wielder) {
        var data = weapon == null || weapon.isBroken() ? null : GemSockets.data(weapon);
        double amount = data == null ? 0 : GemSockets.bonus(data, STAT);
        for (var slot : GearCombat.DEFENSIVE_SLOTS) {
            var equipped = wielder.getItemBySlot(slot);
            if (equipped.isEmpty() || equipped.isBroken()) continue;
            var defense = GemSockets.data(equipped);
            if (defense != null && slot.getName().equals(defense.getStringOr("slot", ""))) {
                amount += GemSockets.bonus(defense, STAT);
            }
        }
        return amount;
    }

    public static void snapshot(Projectile projectile, LivingEntity wielder, @Nullable ItemStack weapon) {
        double amount = weaponAndArmor(weapon, wielder);
        if (amount != 0) projectile.getPersistentData().putDouble(PROJECTILE_BONUS, amount);
    }

    public static double atLaunch(Projectile projectile) {
        return projectile.getPersistentData().getDoubleOr(PROJECTILE_BONUS, 0);
    }
}
