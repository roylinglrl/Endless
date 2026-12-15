package dev.endless.player;

import com.google.common.collect.MapMaker;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Both possible rolls travel with the item. The owner only selects which one is materialized. */
@EventBusSubscriber(modid = "endless")
final class LinkedAffixRolls {
    static final String ENTRIES = "affix_rolls";
    static final String ACTIVE = "linked_affixes_active";
    static final String RANGES_SAVED = "affix_ranges_saved";
    static final String RANGE_ONLY = "range_only";
    private static final String ROLL = "endless:gear_roll";
    private static final ConcurrentMap<CustomData, Boolean> appliedModes = new MapMaker().weakKeys().makeMap();

    record Sample(double base, double value, GearRules.Range range, double draw) {
        double amount(boolean linked) { return linked ? value : base; }
    }

    static Sample sample(GearRules.Affix affix, int tier, SplittableRandom random) {
        var range = affix.rangeAt(tier);
        if (!affix.hasLinkedRoll()) {
            double value = affix.amount().sample(random);
            return new Sample(value, value, range, range.percentile(value));
        }
        double draw = random.nextDouble();
        return new Sample(StormWeapons.electricAffix(affix.id()) ? range.atDraw(draw) : affix.amount().atDraw(draw), range.atDraw(draw), range, draw);
    }

    static Sample fromBase(GearRules.Affix affix, int tier, double base) {
        var range = affix.rangeAt(tier);
        double position = affix.amount().percentile(base);
        return new Sample(base, range.atPercentile(position), range, position);
    }

    static void record(CompoundTag roll, GearRules.Affix affix, Sample sample, boolean linked,
                       int index, Component visible, boolean imprint) {
        if (!StormWeapons.flag(affix.id())) append(roll, snapshot(affix, sample, linked, visible, imprint), index, linked);
    }

    static CompoundTag snapshot(GearRules.Affix affix, Sample sample, boolean linked, Component visible, boolean imprint) {
        var entry = new CompoundTag();
        entry.putString("id", affix.id());
        if (StormWeapons.electricAffix(affix.id())) {
            entry.putDouble("base_min", sample.range().min());
            entry.putDouble("base_max", sample.range().max());
        } else if (fits(sample.base(), affix.amount())) {
            entry.putDouble("base_min", affix.amount().min());
            entry.putDouble("base_max", affix.amount().max());
        }
        entry.putDouble("min", sample.range().min());
        entry.putDouble("max", sample.range().max());
        if (imprint) entry.putBoolean("imprint", true);
        entry.store("text", ComponentSerialization.CODEC, visible);
        if (!affix.hasLinkedRoll()) {
            entry.putBoolean(RANGE_ONLY, true);
            return entry;
        }
        entry.putDouble("base", sample.base());
        entry.putDouble("value", sample.value());
        entry.putDouble("draw", sample.draw());
        entry.putInt("color", affix.color().map(c -> c.getValue()).orElse(0x73b9ed));
        var alternate = RolledGear.affixLine(affix, sample.amount(!linked)).copy().setStyle(visible.getStyle());
        entry.store("other_text", ComponentSerialization.CODEC, alternate);
        return entry;
    }

    static void append(CompoundTag roll, CompoundTag entry, int index, boolean linked) {
        entry.putInt("line", index);
        var list = roll.getListOrEmpty(ENTRIES);
        list.add(entry);
        roll.put(ENTRIES, list);
        if (!entry.getBooleanOr(RANGE_ONLY, false)) roll.putBoolean(ACTIVE, linked);
    }

    static CompoundTag imprint(CompoundTag roll) {
        for (var raw : roll.getListOrEmpty(ENTRIES)) {
            if (raw instanceof CompoundTag entry && entry.getBooleanOr("imprint", false)) return entry;
        }
        return null;
    }

    static ItemStack reconcile(ServerPlayer player, ItemStack stack) {
        var custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null || !custom.contains(ROLL)) return stack;
        boolean linked = AffixLink.enabled(player);
        if (Boolean.valueOf(linked).equals(appliedModes.get(custom))) return stack;
        var roll = RolledGear.read(stack);
        var result = stack;
        boolean migrated = migrate(player, stack, roll);
        if (roll.contains(ACTIVE) && roll.getBooleanOr(ACTIVE, false) != linked) {
            result = withMode(stack, roll, linked);
        } else if (migrated) {
            result = stack.copy();
            RolledGear.setRoll(result, roll);
        }
        appliedModes.put(result.get(DataComponents.CUSTOM_DATA), linked);
        return result;
    }

    /** Store the old item's paired values once, without assigning a shared slot to its viewer. */
    static ItemStack prepareShared(ServerPlayer player, ItemStack stack) {
        if (!RolledGear.isRolled(stack)) return stack;
        var roll = RolledGear.read(stack);
        if (!migrate(player, stack, roll)) return stack;
        var result = stack.copy();
        CustomData.update(DataComponents.CUSTOM_DATA, result, tag -> tag.put(ROLL, roll));
        return result;
    }

    /** Materialize a different mode on a detached copy. The caller owns the roll compound. */
    static ItemStack withMode(ItemStack stack, CompoundTag roll, boolean linked) {
        var result = stack.copy();
        var lines = new ArrayList<>(stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        var modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        var stats = roll.getCompoundOrEmpty("stats");
        var affixes = roll.getCompoundOrEmpty("affixes");
        for (var raw : roll.getListOrEmpty(ENTRIES)) {
            if (!(raw instanceof CompoundTag entry) || entry.getBooleanOr(RANGE_ONLY, false)) continue;
            String id = entry.getStringOr("id", "");
            double base = entry.getDoubleOr("base", 0), value = entry.getDoubleOr("value", 0);
            double amount = linked ? value : base;
            double delta = linked ? value - base : base - value;
            if (stats.contains(id)) stats.putDouble(id, GearRules.round(stats.getDoubleOr(id, 0) + delta));
            if (affixes.contains(id)) affixes.putDouble(id, GearRules.round(affixes.getDoubleOr(id, 0) + delta));
            var before = entry.read("text", ComponentSerialization.CODEC).orElse(null);
            var after = entry.read("other_text", ComponentSerialization.CODEC).orElse(null);
            int index = entry.getIntOr("line", -1);
            if (before != null && after != null) {
                if (index >= 0 && index < lines.size() && before.equals(lines.get(index))) lines.set(index, after);
                entry.store("text", ComponentSerialization.CODEC, after);
                entry.store("other_text", ComponentSerialization.CODEC, before);
            }
            if (entry.getBooleanOr("imprint", false)) {
                roll.putDouble("socket_amount", amount);
                if (after != null) roll.store("socket_component", ComponentSerialization.CODEC, after);
            } else {
                var key = Identifier.tryParse("endless:gear_affix/" + id + "/" + roll.getStringOr("slot", ""));
                for (var modifier : modifiers.modifiers()) {
                    if (key != null && modifier.modifier().is(key)) {
                        modifiers = modifiers.withModifierAdded(modifier.attribute(),
                                new AttributeModifier(key, amount, modifier.modifier().operation()), modifier.slot());
                        break;
                    }
                }
            }
        }
        roll.putBoolean(ACTIVE, linked);
        result.set(DataComponents.ATTRIBUTE_MODIFIERS, modifiers);
        result.set(DataComponents.LORE, new ItemLore(lines));
        CustomData.update(DataComponents.CUSTOM_DATA, result, tag -> tag.put(ROLL, roll));
        return result;
    }

    private static boolean migrate(ServerPlayer player, ItemStack stack, CompoundTag roll) {
        boolean restoredBase = RolledGear.restoreWeaponRanges(player, roll);
        if (roll.getBooleanOr(RANGES_SAVED, false)) return restoredBase;
        var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        var stats = roll.getCompoundOrEmpty("stats");
        var definitions = RolledGear.savedAffixes(player, stack, roll);
        if (lore.isEmpty() || definitions.isEmpty()) return restoredBase;
        boolean hasPairedHistory = roll.contains(ACTIVE);
        int tier = roll.getIntOr("tier", 1);
        String socketId = roll.getStringOr("socket_stat", "");
        var template = SavedStacks.decode(player, roll.get("template"));
        var authored = template.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        int authoredStart = authored.isEmpty() ? -1 : java.util.Collections.lastIndexOfSubList(lore, authored);
        for (var affix : definitions) {
            boolean knownRoll = false;
            boolean knownImprint = false;
            for (var raw : roll.getListOrEmpty(ENTRIES)) {
                if (!(raw instanceof CompoundTag entry) || !affix.id().equals(entry.getStringOr("id", ""))) continue;
                if (entry.getBooleanOr("imprint", false)) knownImprint = true;
                else knownRoll = true;
                double base = entry.getDoubleOr("base", Double.NaN);
                double draw = entry.getDoubleOr("draw", Double.NaN);
                if (!entry.contains("base_min") && fits(base, affix.amount())
                        && (!entry.contains("draw") || draw >= 0 && draw <= 1 && close(base, affix.amount().atDraw(draw)))) {
                    entry.putDouble("base_min", affix.amount().min());
                    entry.putDouble("base_max", affix.amount().max());
                }
            }
            // Do not turn an unrecorded effect on a previously paired item into a new linked roll.
            if (hasPairedHistory && affix.hasLinkedRoll()) continue;
            double socket = socketId.equals(affix.id()) ? roll.getDoubleOr("socket_amount", 0) : 0;
            double base = GearRules.round(stats.getDoubleOr(affix.id(), 0) - socket);
            int socketIndex = -1;
            if (socket > 0) {
                socketIndex = legacyLine(lore, affix, socket, true, authoredStart, authored.size(), -1);
                if (!knownImprint && socketIndex >= 0 && (affix.hasLinkedRoll() || fits(socket, affix.amount()))) record(roll, affix, fromBase(affix, tier, socket), false,
                        socketIndex, lore.get(socketIndex), true);
            }
            if (!knownRoll && base > 0 && (affix.hasLinkedRoll() || fits(base, affix.amount()))) {
                int i = legacyLine(lore, affix, base, false, authoredStart, authored.size(), socketIndex);
                if (i >= 0) record(roll, affix, fromBase(affix, tier, base), false, i, lore.get(i), false);
            }
        }
        roll.putBoolean(RANGES_SAVED, true);
        return true;
    }

    private static boolean fits(double value, GearRules.Range range) {
        if (!Double.isFinite(value)) return false;
        double nearest = range.atPercentile(range.percentile(value));
        return close(value, nearest);
    }

    private static boolean close(double left, double right) {
        return Math.abs(left - right) <= 0.00000051;
    }

    private static int legacyLine(List<Component> lore, GearRules.Affix affix, double base, boolean imprint,
                                  int authoredStart, int authoredLength, int exclude) {
        var expected = RolledGear.affixLine(affix, base);
        for (int n = 0; n < lore.size(); n++) {
            int i = imprint ? lore.size() - 1 - n : n;
            if (i == exclude || authoredStart >= 0 && i >= authoredStart && i < authoredStart + authoredLength) continue;
            var line = lore.get(i);
            var color = line.getStyle().getColor();
            if (color == null || imprint && color.getValue() != 0xeeaa64) continue;
            if (expected.copy().setStyle(line.getStyle()).equals(line)) return i;
        }
        return -1;
    }

    @SubscribeEvent public static void inventory(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var stack = inv.getItem(i);
            var current = reconcile(player, stack);
            if (current != stack) inv.setItem(i, current);
        }
        var cursor = player.containerMenu.getCarried();
        var current = reconcile(player, cursor);
        if (current != cursor) player.containerMenu.setCarried(current);
    }

    private LinkedAffixRolls() {}
}
