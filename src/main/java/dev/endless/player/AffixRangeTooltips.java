package dev.endless.player;

import com.google.common.collect.MapMaker;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class AffixRangeTooltips {
    private record RangeLine(int index, Component original, Component suffix) {}

    private static final int RANGE_COLOR = 0xc8c8c8;
    private static final ConcurrentMap<CustomData, List<RangeLine>> CACHE = new MapMaker().weakKeys().makeMap();

    private AffixRangeTooltips() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void showRanges(ItemTooltipEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer) || !Minecraft.getInstance().hasShiftDown()
                || event.getDisplay().hideTooltip() || !event.getDisplay().shows(DataComponents.LORE)) return;
        var stack = event.getItemStack();
        var lore = stack.get(DataComponents.LORE);
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (lore == null || lore.lines().isEmpty() || data == null || !RolledGear.isRolled(stack)) return;
        var ranges = CACHE.computeIfAbsent(data, AffixRangeTooltips::readRanges);
        if (ranges.isEmpty()) return;

        var tooltip = event.getToolTip();
        int start = findLore(tooltip, lore.styledLines());
        if (start < 0) return;
        for (var line : ranges) {
            if (line.index < lore.lines().size() && line.original.equals(lore.lines().get(line.index))) {
                int row = start + line.index;
                tooltip.set(row, tooltip.get(row).copy().append(line.suffix));
            }
        }
    }

    private static List<RangeLine> readRanges(CustomData data) {
        var roll = data.copyTag().getCompoundOrEmpty("endless:gear_roll");
        boolean linked = roll.getBooleanOr(LinkedAffixRolls.ACTIVE, false);
        var ranges = new ArrayList<RangeLine>();
        var base = roll.getCompoundOrEmpty(RolledGear.BASE_RANGES);
        if (!base.isEmpty()) {
            int rank = roll.getIntOr("upgrades", 0);
            double damage = roll.getDoubleOr("weapon_damage", Double.NaN);
            double min = GearRules.round(base.getDoubleOr("damage_min", 0) + rank);
            double max = GearRules.round(base.getDoubleOr("damage_max", 0) + rank);
            if (base.contains("damage_min") && base.contains("damage_max") && damage >= min && damage <= max)
                ranges.add(new RangeLine(0, RolledGear.damageLine(damage, rank), suffix(min, max)));
            double speed = roll.getCompoundOrEmpty("stats").getDoubleOr("attack_speed", Double.NaN);
            double slowest = base.getDoubleOr("speed_min", Double.NaN);
            double fastest = base.getDoubleOr("speed_max", Double.NaN);
            if (speed >= slowest && speed <= fastest)
                ranges.add(new RangeLine(1, RolledGear.speedLine(speed), suffix(slowest, fastest)));
        }
        for (var raw : roll.getListOrEmpty(LinkedAffixRolls.ENTRIES)) {
            if (!(raw instanceof CompoundTag entry)) continue;
            int index = entry.getIntOr("line", -1);
            double min = entry.getDoubleOr(linked ? "min" : "base_min", Double.NaN);
            double max = entry.getDoubleOr(linked ? "max" : "base_max", Double.NaN);
            if (index < 0 || !Double.isFinite(min) || !Double.isFinite(max) || min >= max) continue;
            entry.read("text", ComponentSerialization.CODEC).ifPresent(original ->
                    ranges.add(new RangeLine(index, original, suffix(min, max))));
        }
        return List.copyOf(ranges);
    }

    private static Component suffix(double min, double max) {
        return Component.literal("[" + RolledGear.number(min) + "-" + RolledGear.number(max) + "]").withColor(RANGE_COLOR);
    }

    // Match the whole lore block, allowing the optional UI mod to recolor each row before this event.
    private static int findLore(List<Component> tooltip, List<Component> lore) {
        int found = -1;
        for (int start = 0; start <= tooltip.size() - lore.size(); start++) {
            int i = 0;
            while (i < lore.size() && sameRow(lore.get(i), tooltip.get(start + i))) i++;
            if (i != lore.size()) continue;
            if (found >= 0) return -1;
            found = start;
        }
        return found;
    }

    private static boolean sameRow(Component expected, Component visible) {
        return expected.getContents().equals(visible.getContents())
                && expected.getSiblings().equals(visible.getSiblings())
                && expected.getStyle().withColor(visible.getStyle().getColor()).equals(visible.getStyle());
    }
}
