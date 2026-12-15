package dev.endless.player;

import dev.endless.ui.UiText;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.component.CustomData;

/** Installed gems live inside the original gear roll, independently of random affixes and smith imprints. */
public final class GemSockets {
    private static final String SOCKETS = "gem_sockets";
    private static final String GEM = "endless:gem";
    static final String NATURAL = "endless:natural_sockets";
    public static final int MAX_SOCKETS = 2;

    public record Socket(Optional<Identifier> gem, int tier, Component effect) {}
    public record Removal(ItemStack gear, ItemStack gem) {}

    private GemSockets() {}

    static void roll(ServerPlayer player, ItemStack equipment, String group, CompoundTag roll, SplittableRandom random) {
        if (!eligible(equipment, group)) return;
        initialize(roll, GemRules.rollCount(player.level().getServer(), random));
    }

    static boolean eligible(ItemStack stack, String group) {
        return group.equals("melee") || group.equals("ranged") || group.equals("armor")
                || group.equals("shield") && stack.getItem() instanceof ShieldItem;
    }

    static void initialize(CompoundTag roll, int count) {
        if (count == 0) return;
        var slots = new ListTag();
        for (int i = 0; i < count; i++) slots.add(new CompoundTag());
        roll.put(SOCKETS, slots);
    }

    public static boolean isEquipment(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (RolledGear.isRolled(stack) || stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(NATURAL)) return true;
        // Plain equipment can be inspected without rolling sockets on it.
        return stack.getMaxStackSize() == 1 && (stack.has(DataComponents.WEAPON) || RolledGear.armorSlot(stack) != null
                || stack.getItem() instanceof ProjectileWeaponItem || stack.getItem() instanceof ShieldItem);
    }

    public static int count(ItemStack gear) {
        var data = data(gear);
        return data == null ? 0 : Math.min(MAX_SOCKETS, data.getListOrEmpty(SOCKETS).size());
    }

    static CompoundTag data(ItemStack stack) {
        if (RolledGear.isRolled(stack)) return RolledGear.read(stack);
        var custom = stack.get(DataComponents.CUSTOM_DATA);
        return custom != null && custom.contains(NATURAL) ? custom.copyTag().getCompoundOrEmpty(NATURAL) : null;
    }

    private static void write(ItemStack stack, CompoundTag record) {
        if (RolledGear.isRolled(stack)) RolledGear.setRoll(stack, record);
        else CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(NATURAL, record));
    }

    public static List<Socket> sockets(ItemStack gear) {
        var data = data(gear);
        if (data == null) return List.of();
        var slots = data.getListOrEmpty(SOCKETS);
        var result = new ArrayList<Socket>();
        for (int i = 0; i < Math.min(MAX_SOCKETS, slots.size()); i++) {
            var slot = slots.getCompoundOrEmpty(i);
            var gem = slot.getString("id").map(Identifier::tryParse);
            var line = gem.isPresent() ? new GemRules.Effect(slot.getStringOr("stat", ""), slot.getDoubleOr("amount", 0)).text() : Component.empty();
            result.add(new Socket(gem, slot.getIntOr("tier", 0), line));
        }
        return List.copyOf(result);
    }

    static int highestInstalled(ItemStack gear) {
        var data = data(gear);
        if (data == null) return 0;
        var slots = data.getListOrEmpty(SOCKETS);
        int highest = 0;
        for (int i = 0; i < Math.min(MAX_SOCKETS, slots.size()); i++) {
            var slot = slots.getCompoundOrEmpty(i);
            if (!slot.isEmpty()) highest = Math.max(highest, slot.getIntOr("tier", 1));
        }
        return highest;
    }

    static double bonus(CompoundTag roll, String stat) {
        if (!roll.contains(SOCKETS)) return 0;
        var slots = roll.getListOrEmpty(SOCKETS);
        double amount = 0;
        for (int i = 0; i < Math.min(MAX_SOCKETS, slots.size()); i++) {
            var slot = slots.getCompoundOrEmpty(i);
            if (stat.equals(slot.getStringOr("stat", ""))) amount += slot.getDoubleOr("amount", 0);
        }
        return amount;
    }

    static void preserve(ItemStack original, ItemStack result) {
        var source = data(original);
        var old = source == null ? new ListTag() : source.getListOrEmpty(SOCKETS);
        var roll = RolledGear.read(result);
        if (old.isEmpty() && !roll.contains(SOCKETS)) return;
        if (old.isEmpty()) roll.remove(SOCKETS);
        else roll.put(SOCKETS, old.copy());
        RolledGear.setRoll(result, roll);
    }

    static void resize(ItemStack original, ItemStack result, int count) {
        if (count < 0 || count > MAX_SOCKETS) throw new IllegalArgumentException("Invalid socket count: " + count);
        if (count > 0 && !eligible(result, RolledGear.group(result))) throw new UiText.Failure("admin_no_sockets");
        var source = data(original);
        var slots = source == null ? new ListTag() : source.getListOrEmpty(SOCKETS).copy();
        // Remove empty sockets from the end first, keeping installed gems in place whenever possible.
        for (int i = slots.size() - 1; i >= 0 && slots.size() > count; i--) {
            if (slots.getCompoundOrEmpty(i).isEmpty()) slots.remove(i);
        }
        if (slots.size() > count) throw new UiText.Failure("admin_gem_slots", slots.size());
        while (slots.size() < count) slots.add(new CompoundTag());
        var roll = RolledGear.read(result);
        if (count == 0) roll.remove(SOCKETS);
        else roll.put(SOCKETS, slots);
        RolledGear.setRoll(result, roll);
    }

    public static boolean isGem(ServerPlayer player, ItemStack gem) {
        return !gem.isEmpty() && !RolledGear.isRolled(gem) && GemRules.definition(player, gem) != null;
    }

    private static CompoundTag gemData(ItemStack gem) {
        var custom = gem.get(DataComponents.CUSTOM_DATA);
        return custom == null || !custom.contains(GEM) ? new CompoundTag() : custom.copyTag().getCompoundOrEmpty(GEM);
    }

    public static int gemTier(ItemStack gem) {
        int tier = gemData(gem).getIntOr("tier", 1);
        return tier >= 1 && tier <= 10 ? tier : 0;
    }

    public static ItemStack withTier(ItemStack gem, int tier) {
        return withTier(gem, tier, GemRules.bundled(gem));
    }

    public static ItemStack withTier(ServerPlayer player, ItemStack gem, int tier) {
        return withTier(gem, tier, GemRules.definition(player, gem));
    }

    static ItemStack withTier(ItemStack gem, int tier, GemRules.Definition def) {
        if (tier < 1 || tier > 10) throw new IllegalArgumentException("Gem tier must be 1 through 10");
        if (gem.isEmpty() || def == null) return ItemStack.EMPTY;
        var stack = gem.copy();
        var data = new CompoundTag();
        data.putInt("tier", tier);
        data.putString("id", BuiltInRegistries.ITEM.getKey(gem.getItem()).toString());
        storeEffect(data, "weapon", def.weapon().at(tier));
        storeEffect(data, "armor", def.defense().at(tier));
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.put(GEM, data));
        var bundled = GemRules.bundled(gem);
        var base = stack.getPrototype().getOrDefault(DataComponents.ITEM_NAME, Component.translatable(stack.getItem().getDescriptionId()));
        // Built-in names are resolved from the tier, including on stacks saved before tier names existed.
        // Synchronize an explicit name when the server's pack supplies different names.
        if (bundled != null && bundled.names().equals(def.names())) {
            stack.set(DataComponents.ITEM_NAME, base);
        } else {
            var name = def.name(tier, base);
            // A pack can use the plain base name for a tier. Keep that override distinct from the item prototype.
            stack.set(DataComponents.ITEM_NAME, bundled != null && name.equals(base) ? Component.empty().append(name) : name);
        }
        return stack;
    }

    private static void storeEffect(CompoundTag gem, String group, GemRules.Effect effect) {
        var data = new CompoundTag();
        data.putString("stat", effect.stat());
        data.putDouble("amount", effect.amount());
        gem.put(group, data);
    }

    private static GemRules.Effect effect(CompoundTag data, String group, GemRules.Definition definition, int tier) {
        var stored = data.getCompoundOrEmpty(group);
        if (stored.contains("stat") && stored.contains("amount")) {
            String stat = stored.getStringOr("stat", "");
            double amount = stored.getDoubleOr("amount", 0);
            if (GemRules.allowed(group, stat) && Double.isFinite(amount) && amount > 0 && amount <= 10000)
                return new GemRules.Effect(stat, amount);
        }
        if (definition == null) return null;
        return group.equals("weapon") ? definition.weapon().at(tier) : definition.defense().at(tier);
    }

    private static CompoundTag snapshot(ItemStack gem) {
        var data = gemData(gem);
        return BuiltInRegistries.ITEM.getKey(gem.getItem()).toString().equals(data.getStringOr("id", "")) ? data : new CompoundTag();
    }

    public static List<Component> looseEffects(ItemStack gem) {
        if (gem.isEmpty()) return List.of();
        int tier = gemTier(gem);
        if (tier == 0) return List.of();
        var data = snapshot(gem);
        var def = GemRules.bundled(gem);
        var attack = effect(data, "weapon", def, tier);
        var defense = effect(data, "armor", def, tier);
        return attack != null && defense != null ? List.of(attack.text(), defense.text()) : List.of();
    }

    public static ItemStack randomGem(ServerPlayer player, SplittableRandom random, int tier) {
        return GemRules.randomGem(player, random, tier);
    }

    public static ItemStack installed(ServerPlayer player, ItemStack gear, int index) {
        return installed(player.registryAccess(), gear, index);
    }

    public static ItemStack installed(HolderLookup.Provider registries, ItemStack gear, int index) {
        var record = data(gear);
        if (record == null) return ItemStack.EMPTY;
        var slots = record.getListOrEmpty(SOCKETS);
        if (index < 0 || index >= Math.min(MAX_SOCKETS, slots.size())) return ItemStack.EMPTY;
        return SavedStacks.decode(registries, slots.getCompoundOrEmpty(index).get("item"));
    }

    public static Optional<ItemStack> insert(ServerPlayer player, ItemStack gear, int index, ItemStack gem) {
        if (gear.getCount() != 1 || !isGem(player, gem)) return Optional.empty();
        var roll = data(gear);
        if (roll == null) return Optional.empty();
        var slots = roll.getListOrEmpty(SOCKETS);
        int tier = gemTier(gem);
        if (tier == 0 || tier > roll.getIntOr("tier", 0) || index < 0 || index >= Math.min(MAX_SOCKETS, slots.size())
                || !slots.getCompoundOrEmpty(index).isEmpty()) return Optional.empty();
        String group = roll.getStringOr("group", "");
        String kind = group.equals("melee") || group.equals("ranged") ? "weapon" : "armor";
        var effect = effect(snapshot(gem), kind, GemRules.definition(player, gem), tier);
        var entry = new CompoundTag();
        entry.putString("id", BuiltInRegistries.ITEM.getKey(gem.getItem()).toString());
        entry.putInt("tier", tier);
        entry.putString("stat", effect.stat());
        entry.putDouble("amount", effect.amount());
        entry.put("item", SavedStacks.save(player, gem.copyWithCount(1)));
        slots.set(index, entry);
        var result = gear.copy();
        write(result, roll);
        return Optional.of(result);
    }

    public static Optional<Removal> remove(ServerPlayer player, ItemStack gear, int index) {
        if (gear.getCount() != 1) return Optional.empty();
        var roll = data(gear);
        if (roll == null) return Optional.empty();
        var slots = roll.getListOrEmpty(SOCKETS);
        if (index < 0 || index >= Math.min(MAX_SOCKETS, slots.size())) return Optional.empty();
        var gem = SavedStacks.decode(player, slots.getCompoundOrEmpty(index).get("item"));
        if (gem.isEmpty() || gem.getCount() != 1) return Optional.empty();
        slots.set(index, new CompoundTag());
        var result = gear.copy();
        write(result, roll);
        return Optional.of(new Removal(result, gem));
    }
}
