package dev.endless.player;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

@EventBusSubscriber(modid = "endless")
public final class GearCombat {
    static final EquipmentSlot[] DEFENSIVE_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND
    };

    private GearCombat() {}

    @SubscribeEvent
    public static void crafted(net.neoforged.neoforge.event.entity.player.PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && ExpeditionKit.hasKit(player) && RolledGear.isRolled(event.getCrafting())) {
            var state=ExpeditionKit.backup(player);
            state.putLong("equipment_crafted",state.getLongOr("equipment_crafted", 0L)+1);
            dev.endless.ui.Codex.discoverGear(player,event.getCrafting());
        }
    }

    public static double rangedDamage(AbstractArrow arrow, double arrowBase) {
        // Vanilla saves a copy of the firing bow on the projectile, including across chunk unload.
        var weapon = arrow.getWeaponItem();
        if (weapon == null || !RolledGear.group(weapon).equals("ranged")) return arrowBase;
        double damage = RolledGear.weaponDamage(weapon);
        // A normal arrow's damage constant is 2; a fully drawn bow fires at speed 3.
        return damage > 0 ? arrowBase * damage / 6 : arrowBase;
    }

    private static double defensiveStat(ServerPlayer wearer, String stat) {
        double value = 0;
        for (var slot : DEFENSIVE_SLOTS) {
            var stack = wearer.getItemBySlot(slot);
            if (!stack.isEmpty() && RolledGear.activeIn(stack, slot)) value += RolledGear.stat(stack, stat);
        }
        return value;
    }

    @SubscribeEvent
    public static void defend(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer wearer)) return;
        var source = event.getSource();
        if (!(source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypes.PLAYER_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.STING))) return;
        double reduction = defensiveStat(wearer, "guard_percent");
        if (reduction > 0) event.setAmount((float)(event.getAmount() * Math.max(0, 1 - reduction / 100)));
    }
}
