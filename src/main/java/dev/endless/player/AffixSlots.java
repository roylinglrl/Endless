package dev.endless.player;

import java.util.ArrayList;
import java.util.HashSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

/** Reconcile pre-slot equipment without drawing new stats or touching gem sockets. */
final class AffixSlots {
    private AffixSlots() {}

    private static final java.util.Set<String> RETIRED = java.util.Set.of(
            "fire_damage", "fire_ward_percent", "leech", "frost_seconds", "recovery", "emberburst", "frostguard");

    static boolean hasRetired(CompoundTag roll) {
        if (RETIRED.contains(roll.getStringOr("ability", "")) || retiredImprint(roll)) return true;
        var stats = roll.getCompoundOrEmpty("stats");
        return RETIRED.stream().anyMatch(stats::contains);
    }

    private static boolean retiredImprint(CompoundTag roll) {
        // The original fixed fire engraving predates the socket_stat field.
        return roll.getBooleanOr("socket", false) && RETIRED.contains(roll.getStringOr("socket_stat", "fire_damage"));
    }

    static CompoundTag restoreSections(ServerPlayer player, ItemStack stack, CompoundTag roll, GearRules.Table table,
                                       net.minecraft.resources.Identifier rules, String defaultImprint) {
        var sections = new CompoundTag();
        var labels = new CompoundTag();
        roll.put(RolledGear.AFFIX_LABELS, labels);
        var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        var authored = SavedStacks.decode(player, roll.get("template")).getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        int authoredStart = authored.isEmpty() ? -1 : java.util.Collections.lastIndexOfSubList(lore, authored);
        var stats = roll.getCompoundOrEmpty("stats");
        String imprint = roll.getStringOr("socket_stat", defaultImprint);
        for (var affix : table.affixes()) {
            if (!stats.contains(affix.id())) continue;
            for (var raw : roll.getListOrEmpty(LinkedAffixRolls.ENTRIES)) {
                if (!(raw instanceof CompoundTag entry) || !affix.id().equals(entry.getStringOr("id", ""))) continue;
                int index = entry.getIntOr("line", -1);
                if (index >= 0 && index < lore.size()) recordSection(sections, labels, Integer.toString(index), affix, rules);
            }
            // Flag effects and older engravings can have visible lore without a numeric roll record.
            var expected = RolledGear.affixLine(affix, stats.getDoubleOr(affix.id(), 0)).getContents();
            for (int i = 0; i < lore.size(); i++) {
                if (authoredStart >= 0 && i >= authoredStart && i < authoredStart + authored.size()) continue;
                var contents = lore.get(i).getContents();
                String key = contents instanceof TranslatableContents text ? text.getKey() : "";
                String index = Integer.toString(i);
                if (!sections.contains(index) && (contents.equals(expected) || key.equals("endless.gear.affix." + affix.id())
                        || key.startsWith("endless.gear.socket.") && imprint.equals(affix.id())))
                    recordSection(sections, labels, index, affix, rules);
            }
        }
        return sections;
    }

    private static void recordSection(CompoundTag sections, CompoundTag labels, String index, GearRules.Affix affix,
                                      net.minecraft.resources.Identifier rules) {
        sections.putString(index, affix.type());
        if (!affix.type().equals("regular"))
            labels.store(index, net.minecraft.network.chat.ComponentSerialization.CODEC, affix.tooltipName(rules));
    }

    static boolean migrate(ServerPlayer player, ItemStack stack, CompoundTag roll, GearRules.Table table) {
        var stats = roll.getCompoundOrEmpty("stats");
        var affixes = roll.getCompoundOrEmpty("affixes");
        var removed = new HashSet<String>();
        boolean clearImprint = retiredImprint(roll);
        if (clearImprint) removed.add(roll.getStringOr("socket_stat", "fire_damage"));
        if (clearImprint) {
            for (String key : java.util.List.of("socket", "socket_stat", "socket_amount", "socket_lore", "socket_component"))
                roll.remove(key);
        }
        if (RETIRED.contains(roll.getStringOr("ability", ""))) {
            removed.add(roll.getStringOr("ability", ""));
            roll.remove("ability");
        }
        String imprint = roll.getStringOr("socket_stat","");
        String unique = roll.getStringOr("ability","");
        if (StormWeapons.unique(stack)) unique = "intrinsic";
        if (stack.is(ArsenalItems.RIFT_BOW.get())) unique = "rift_shot";
        if (stack.is(ArsenalItems.STORM_PIKE.get())) unique = "stormforge";
        String special = table.affixes().stream().anyMatch(a -> a.id().equals(imprint) && a.type().equals("special")) ? imprint : "";
        var retired = roll.getCompoundOrEmpty("retired_affixes");
        for (String id : RETIRED) {
            if (!stats.contains(id) && !affixes.contains(id)) continue;
            if (stats.contains(id)) retired.putDouble(id, stats.getDoubleOr(id, 0d));
            stats.remove(id);
            affixes.remove(id);
            removed.add(id);
        }
        for (var definition : table.affixes()) {
            String id = definition.id();
            if (!stats.contains(id)) continue;
            if (definition.type().equals("special")) {
                if (special.isEmpty()) special = id;
                if (special.equals(id)) {
                    if (!id.equals(imprint) || !roll.contains("socket_amount")) continue;
                    double retained = roll.getDoubleOr("socket_amount",0d);
                    double excess = stats.getDoubleOr(id,0d) - retained;
                    if (excess < .000001) continue;
                    retired.putDouble(id,excess);
                    stats.putDouble(id,retained);
                    affixes.putDouble(id,retained);
                    removed.add(id);
                    continue;
                }
            } else if (definition.type().equals("ability") || definition.type().equals("unique")) {
                if (unique.isEmpty()) unique = id;
                if (unique.equals(id)) continue;
            } else continue;
            retired.putDouble(id,stats.getDoubleOr(id,0d));
            removed.add(id);
            stats.remove(id);
            affixes.remove(id);
            if (roll.getStringOr("ability","").equals(id)) roll.remove("ability");
        }
        roll.putInt("special_count",special.isEmpty()?0:1);
        if (removed.isEmpty()) return false;
        roll.put("retired_affixes",retired);
        var oldLines = stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines();
        var authored = SavedStacks.decode(player,roll.get("template")).getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines();
        int authoredStart = authored.isEmpty() ? -1 : java.util.Collections.lastIndexOfSubList(oldLines,authored);
        var records = roll.getListOrEmpty(LinkedAffixRolls.ENTRIES);
        var dropLines = new HashSet<Integer>();
        for (int i=records.size()-1;i>=0;i--) {
            var entry=records.getCompoundOrEmpty(i);
            if (removed.contains(entry.getStringOr("id","")) && (clearImprint || !entry.getBooleanOr("imprint",false))) {
                dropLines.add(entry.getIntOr("line",-1));
                records.remove(i);
            }
        }
        var lines = new ArrayList<Component>();
        int[] newIndex = new int[oldLines.size()];
        for (int i=0;i<oldLines.size();i++) {
            var line=oldLines.get(i);
            boolean authoredLine=authoredStart>=0 && i>=authoredStart && i<authoredStart+authored.size();
            boolean marked=dropLines.contains(i);
            if (clearImprint && line.getContents() instanceof TranslatableContents key
                    && key.getKey().startsWith("endless.gear.socket.")) marked=true;
            if (line.getContents() instanceof TranslatableContents key && key.getKey().startsWith("endless.gear.affix.")) {
                String id=key.getKey().substring("endless.gear.affix.".length());
                marked |= removed.contains(id) && !(id.equals(imprint) && i==oldLines.size()-1);
            }
            newIndex[i]=lines.size();
            if (authoredLine || !marked) lines.add(line);
        }
        for (var tag:records) if (tag instanceof CompoundTag entry) {
            int index=entry.getIntOr("line",-1);
            if (index>=0 && index<newIndex.length) entry.putInt("line",newIndex[index]);
        }
        stack.set(DataComponents.LORE,new ItemLore(lines));
        var mods=stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY);
        String slot=roll.getStringOr("slot","");
        var retained=mods.modifiers().stream().filter(e -> {
            var key=e.modifier().id();
            return !key.getNamespace().equals("endless") || removed.stream().noneMatch(id -> key.getPath().equals("gear_affix/"+id+"/"+slot));
        }).toList();
        if (retained.size()!=mods.modifiers().size()) stack.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(retained));
        return true;
    }
}
