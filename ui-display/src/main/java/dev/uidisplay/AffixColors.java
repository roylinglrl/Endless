package dev.uidisplay;

import com.google.common.collect.MapMaker;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

final class AffixColors {
    private record Line(int index, Component original, int color) {}

    private static final String ROLL = "endless:gear_roll";
    // A new roll or mode switch replaces the immutable component, invalidating its cached colors.
    private static final ConcurrentMap<CustomData, List<Line>> CACHE = new MapMaker().weakKeys().makeMap();

    private AffixColors() {}

    static void styleTooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var lore = stack.get(DataComponents.LORE);
        if (lore == null || !event.getDisplay().shows(DataComponents.LORE)) return;
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(ROLL)) return;
        var lines = CACHE.computeIfAbsent(data, AffixColors::readLines);
        if (lines.isEmpty()) return;

        var tooltip = event.getToolTip();
        var styledLore = lore.styledLines();
        int start = Collections.indexOfSubList(tooltip, styledLore);
        if (start < 0 || start != Collections.lastIndexOfSubList(tooltip, styledLore)) return;
        for (var line : lines) {
            if (line.index < lore.lines().size() && lore.lines().get(line.index).equals(line.original)) {
                int row = start + line.index;
                tooltip.set(row, tooltip.get(row).copy().withColor(line.color));
            }
        }
    }

    private static List<Line> readLines(CustomData data) {
        var roll = data.copyTag().getCompoundOrEmpty(ROLL);
        if (!roll.getBooleanOr("linked_affixes_active", false)) return List.of();
        var result = new ArrayList<Line>();
        for (var tag : roll.getListOrEmpty("affix_rolls")) {
            if (!(tag instanceof CompoundTag entry)) continue;
            int index = entry.getIntOr("line", -1);
            int rgb = entry.getIntOr("color", -1);
            var text = entry.get("text");
            double min = entry.getDoubleOr("min", Double.NaN);
            double max = entry.getDoubleOr("max", Double.NaN);
            double value = entry.getDoubleOr("value", Double.NaN);
            if (index < 0 || index >= ItemLore.MAX_LINES || rgb < 0 || rgb > 0xffffff || text == null
                    || !Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(value) || min > max) continue;
            double fraction = min == max ? 0.5 : Math.clamp((value - min) / (max - min), 0, 1);
            int color = colorFor(rgb, (float)fraction);
            ComponentSerialization.CODEC.parse(NbtOps.INSTANCE, text).result().ifPresent(original ->
                    result.add(new Line(index, original, color)));
        }
        return List.copyOf(result);
    }

    private static int colorFor(int rgb, float fraction) {
        int vivid = ARGB.opaque(rgb);
        // Keep dark pack-defined hues legible against the game's dark tooltip backgrounds.
        double brightness = 0.2126 * ARGB.red(rgb) + 0.7152 * ARGB.green(rgb) + 0.0722 * ARGB.blue(rgb);
        if (brightness < 175) vivid = ARGB.srgbLerp((float)((175 - brightness) / (255 - brightness)), vivid, 0xffffffff);
        int muted = ARGB.srgbLerp(0.24f, 0xff9698a0, vivid);
        return ARGB.srgbLerp(fraction, muted, vivid) & 0xffffff;
    }
}
