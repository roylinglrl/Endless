package dev.endless.player;

import dev.endless.run.DifficultyScaling;

import dev.endless.ui.UiText;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.nbt.NbtOps;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.function.ToIntFunction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class RolledGear {
    private static final String DATA = "endless:gear_roll";
    static final String BASE_RANGES = "weapon_base_ranges";
    static final String AFFIX_SECTIONS = "affix_sections";
    static final String AFFIX_LABELS = "affix_labels";
    private static final int BASE_COLOR = 0xcdd0d2;
    private static final AttributeModifier.Operation ADD = AttributeModifier.Operation.ADD_VALUE;
    private static final Identifier DEFAULT_RULES = Identifier.fromNamespaceAndPath("endless", "expedition");
    private static final DataCatalog<GearRules.Table, Tables> TABLES =
            new DataCatalog<>("gear_rules", GearRules.Table.CODEC, Tables::from);
    private static final DataCatalog<GearRules.Profile, Profiles> PROFILES =
            new DataCatalog<>("gear_profiles", GearRules.Profile.CODEC, Profiles::from);

    public record CodexAffix(String key, String kind, String name, Component description, Identifier icon) {
        public CodexAffix(String key, String kind, String name, String description, Identifier icon) {
            this(key, kind, name, text(key, "detail", description), icon);
        }

        public static Component text(String key, String field, String authored) {
            return UiText.data("endless.codex.affix." + key.replace(':', '.').replace('/', '.') + "." + field, authored);
        }
    }

    private static String affixKey(Identifier rules, String affix) { return rules + "/" + affix; }

    private record Tables(Map<Identifier, GearRules.Table> rules, Map<String, CodexAffix> entries,
                          List<CodexAffix> pages) {
        static Tables from(Map<Identifier, GearRules.Table> definitions) {
            var defaults = new HashMap<String, GearRules.Affix>();
            var standard = definitions.get(DEFAULT_RULES);
            if (standard != null) standard.affixes().forEach(a -> defaults.put(a.id(), a));
            var entries = new HashMap<String, CodexAffix>();
            var pages = new LinkedHashSet<CodexAffix>();
            definitions.forEach((rules, table) -> {
                for (var affix : table.affixes()) {
                    String local = affixKey(rules, affix.id());
                    String key = local;
                    var text = affix.bookEntry();
                    var base = defaults.get(affix.id());
                    if (base != null && base.type().equals(affix.type()) && base.attribute().equals(affix.attribute())) {
                        // A copied standard effect can share its discovery even if the new table rolls other amounts.
                        var baseText = base.bookEntry();
                        if (affix.codex().isEmpty() && affix.tooltipText().equals(base.tooltipText())) text = baseText;
                        if (text.equals(baseText)) key = affixKey(DEFAULT_RULES, affix.id());
                    }
                    var entry = new CodexAffix(key, affix.type(), text.name(), text.description(), text.icon());
                    entries.put(local, entry);
                    pages.add(entry);
                }
            });
            return new Tables(Map.copyOf(definitions), Map.copyOf(entries), List.copyOf(pages));
        }
    }

    private record Profiles(Map<Identifier, GearRules.Profile> explicit, Map<String, GearRules.Profile> defaults) {
        static Profiles from(Map<Identifier, GearRules.Profile> entries) {
            var explicit = new HashMap<Identifier, GearRules.Profile>();
            var defaults = new HashMap<String, GearRules.Profile>();
            for (var p : entries.values()) {
                if (p.items().isEmpty()) defaults.put(p.family(), p);
                else p.items().forEach(id -> explicit.put(id, p));
            }
            return new Profiles(Map.copyOf(explicit), Map.copyOf(defaults));
        }

        GearRules.Profile forItem(ItemStack stack) {
            var profile = explicit.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            if (profile != null) return profile;
            Item item = stack.getItem();
            if (stack.is(ItemTags.SWORDS) || stack.is(ArsenalItems.SPEAR.get())) return defaults.get("sword");
            if (stack.is(ItemTags.AXES)) return defaults.get("axe");
            if (item instanceof BowItem) return defaults.get("bow");
            if (item instanceof CrossbowItem) return defaults.get("crossbow");
            if (item instanceof ShieldItem) return defaults.get("shield");
            if (armorSlot(stack) != null)
                return defaults.get("armor");
            return null;
        }
    }

    static EquipmentSlot armorSlot(ItemStack stack) {
        var equippable = stack.get(DataComponents.EQUIPPABLE);
        return equippable != null && equippable.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR ? equippable.slot() : null;
    }

    @SubscribeEvent
    public static void register(AddServerReloadListenersEvent event) {
        PROFILES.register(event);
        TABLES.register(event);
    }

    public static boolean isRolled(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(DATA);
    }

    // Only private read access. Mutations always go through CustomData.update to preserve component equality.
    @SuppressWarnings("deprecation")
    static CompoundTag read(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty(DATA);
    }

    static void setRoll(ItemStack stack, CompoundTag roll) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.put(DATA, roll));
    }

    public static double stat(ItemStack stack, String key) {
        var roll = GemSockets.data(stack);
        if (roll == null) return 0;
        return GearRules.round(roll.getCompoundOrEmpty("stats").getDoubleOr(key, 0.0) + GemSockets.bonus(roll, key));
    }

    public static double weaponDamage(ItemStack stack) {
        return isRolled(stack) ? weaponDamage(read(stack)) : 0;
    }

    private static double weaponDamage(CompoundTag roll) {
        if (roll.contains("weapon_damage")) return roll.getDoubleOr("weapon_damage", 0);
        var stats = roll.getCompoundOrEmpty("stats");
        double low = stats.getDoubleOr("damage_min", 0);
        return low > 0 ? GearRules.midpointDamage(low, stats.getDoubleOr("damage_max", low)) : 0;
    }

    public static String quality(ItemStack stack) {
        if (StormWeapons.unique(stack) && !ExpeditionKit.isStartingItem(stack)) return "unique";
        if (!isRolled(stack) && (stack.is(ArsenalItems.STORM_PIKE.get()) || stack.is(ArsenalItems.RIFT_BOW.get()))) return "fine";
        return isRolled(stack) ? read(stack).getStringOr("quality", "") : "";
    }

    public static String group(ItemStack stack) { return isRolled(stack) ? read(stack).getStringOr("group", "") : ""; }

    public static String codexGroup(ServerPlayer player, ItemStack stack) {
        return profileGroup(player.level().getServer(), stack);
    }

    static String profileGroup(net.minecraft.server.MinecraftServer server, ItemStack stack) {
        var profile = PROFILES.get(server).forItem(stack);
        return profile == null ? "" : profile.group();
    }

    public static List<CodexAffix> codexAffixes(ServerPlayer player) { return TABLES.get(player).pages(); }

    static Optional<CodexAffix> standardAttributeAffix(ServerPlayer player, String name, Holder<Attribute> attribute) {
        var tables = TABLES.get(player);
        var table = tables.rules().get(DEFAULT_RULES);
        if (table == null) return Optional.empty();
        return table.affixes().stream().filter(a -> a.attribute().filter(attribute::equals).isPresent())
                .map(a -> tables.entries().get(affixKey(DEFAULT_RULES, a.id())))
                .filter(entry -> entry.name().equals(name)).findFirst();
    }

    public static List<String> discoveredAffixes(ServerPlayer player, ItemStack stack) {
        if (!isRolled(stack)) return List.of();
        var roll = read(stack);
        var rules = Identifier.tryParse(roll.getStringOr("rules", ""));
        if (!roll.contains("rules")) {
            var profile = PROFILES.get(player).forItem(stack);
            rules = profile == null ? null : profile.rules();
        }
        if (rules == null) return List.of();
        var tables = TABLES.get(player);
        var table = tables.rules().get(rules);
        if (table == null) return List.of();
        var stats = roll.getCompoundOrEmpty("affixes");
        String ability = roll.getStringOr("ability", "");
        var found = new ArrayList<String>();
        for (var affix : table.affixes()) {
            boolean present = affix.type().equals("ability") ? affix.id().equals(ability) : stats.contains(affix.id());
            if (present) found.add(tables.entries().get(affixKey(rules, affix.id())).key());
        }
        return List.copyOf(found);
    }

    static List<GearRules.Affix> savedAffixes(ServerPlayer player, ItemStack stack, CompoundTag roll) {
        var rules = rulesOf(player, stack, roll);
        if (rules == null) return List.of();
        var table = TABLES.get(player).rules().get(rules);
        if (table == null) return List.of();
        var stats = roll.getCompoundOrEmpty("stats");
        return table.affixes().stream().filter(a -> stats.contains(a.id())).toList();
    }

    private static Identifier rulesOf(ServerPlayer player, ItemStack stack, CompoundTag roll) {
        if (roll.contains("rules")) return Identifier.tryParse(roll.getStringOr("rules", ""));
        var profile = PROFILES.get(player).forItem(stack);
        return profile == null ? null : profile.rules();
    }

    /** Old rolls already contain the actual effects; base stats, gem sockets and enchantments are separate. */
    static ItemStack normalizeAffixName(ServerPlayer player, ItemStack stack) {
        if (!isRolled(stack) || GearNames.hasPrefixes(stack)) return stack;
        var roll = read(stack);
        if (roll.contains(AFFIX_LABELS)) return stack;
        var rules = rulesOf(player, stack, roll);
        var table = rules == null ? null : TABLES.get(player).rules().get(rules);
        return normalizeAffixName(stack, roll, rules, table);
    }

    private static ItemStack normalizeAffixName(ItemStack stack, CompoundTag roll, Identifier rules, GearRules.Table table) {
        var ids = new LinkedHashSet<>(roll.getCompoundOrEmpty(roll.contains("affixes") ? "affixes" : "stats").keySet());
        String ability = roll.getStringOr("ability", "");
        if (!ability.isEmpty()) ids.add(ability);
        if (roll.getBooleanOr("socket", false)) ids.add(roll.getStringOr("socket_stat", defaultImprint(roll)));
        if (ids.isEmpty() && !GearNames.hasPrefixes(stack)) return stack;
        var names = new ArrayList<Component>();
        if (table != null) {
            for (var affix : table.affixes()) {
                if (ids.remove(affix.id()) && affix.type().equals("regular")) names.add(affix.namePrefix(rules));
            }
        }
        if (names.isEmpty() && !GearNames.hasPrefixes(stack)) return stack;
        var result = stack.copy();
        GearNames.set(result, names);
        return result;
    }

    static ItemStack applyAffixLimits(ServerPlayer player, ItemStack stack) {
        if (!isRolled(stack)) return stack;
        var data = read(stack);
        boolean limited = data.getBooleanOr("limited_affixes",false) && !AffixSlots.hasRetired(data);
        if (limited && data.contains(AFFIX_SECTIONS) && data.contains(AFFIX_LABELS)) return stack;
        var rules = rulesOf(player,stack,data);
        var table = rules == null ? null : TABLES.get(player).rules().get(rules);
        if (table == null) return stack;
        var result = stack.copy();
        if (!limited) AffixSlots.migrate(player,result,data,table);
        result = normalizeAffixName(result,data,rules,table);
        data.putBoolean("limited_affixes",true);
        data.put(AFFIX_SECTIONS, AffixSlots.restoreSections(player, result, data, table, rules, defaultImprint(data)));
        setRoll(result,data);
        return result;
    }

    static ItemStack normalizeAffixLore(ServerPlayer player, ItemStack stack) {
        var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        if (lore.isEmpty() || !isRolled(stack)) return stack;
        var roll = read(stack);
        var rolled = savedAffixes(player, stack, roll);
        String socket = roll.getBooleanOr("socket", false) ? roll.getStringOr("socket_stat", "") : null;
        List<Component> updated = null;
        int authoredStart = -1, authoredEnd = -1;
        for (int i = 0; i < lore.size(); i++) {
            var old = lore.get(i);
            var replacement = normalizeAffixLine(old, rolled, socket);
            if (replacement == old) continue;
            if (updated == null) {
                updated = new ArrayList<>(lore);
                var template = SavedStacks.decode(player, roll.get("template"));
                var authored = template.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
                if (!authored.isEmpty()) {
                    authoredStart = java.util.Collections.lastIndexOfSubList(lore, authored);
                    if (authoredStart >= 0) authoredEnd = authoredStart + authored.size();
                }
            }
            if (i < authoredStart || i >= authoredEnd) updated.set(i, replacement);
        }
        if (updated == null || updated.equals(lore)) return stack;
        var result = stack.copy();
        result.set(DataComponents.LORE, new ItemLore(updated));
        return result;
    }

    private static Component normalizeAffixLine(Component line, List<GearRules.Affix> rolled, String socket) {
        if (!line.getSiblings().isEmpty()) return line;
        if (line.getContents() instanceof TranslatableContents key) {
            if (key.getArgs().length != 1) return line;
            if (socket != null && key.getKey().equals("endless.gear.imprint")) {
                var value = key.getArgs()[0];
                Component effect = value instanceof Component c ? c : value instanceof String s ? Component.literal(s) : null;
                if (effect == null) return line;
                var inner = normalizeAffixLine(effect, rolled, null);
                return inner.copy().withStyle(line.getStyle());
            }
            String fallback = key.getFallback();
            if (fallback == null || !fallback.contains(" · ")) return line;
            var value = key.getArgs()[0].toString();
            for (var affix : rolled) {
                if (key.getKey().equals("endless.gear.affix." + affix.id()) &&
                        value.equals(affix.legacyAmount(fallback.replace("%1$s", value).replace("%%", "%"))))
                    return affixLine(affix, value).copy().setStyle(line.getStyle());
            }
        } else if (line.getContents() instanceof PlainTextContents plain && plain.text().contains(" · ")) {
            String text = plain.text();
            if (socket != null && (socket.isEmpty() || socket.equals("fire_damage"))
                    && (text.equals("火晶 · +2 火焰伤害") || text.equals("Fire Crystal · +2 fire damage")))
                return Component.translatable("endless.gear.socket.fire", 2).setStyle(line.getStyle());
            if (socket != null && (socket.isEmpty() || socket.equals("fire_ward_percent"))
                    && (text.equals("火晶 · 火焰减伤 10%") || text.equals("Fire Crystal · 10% less fire damage")))
                return Component.translatable("endless.gear.socket.ward", 10).setStyle(line.getStyle());
            boolean imprint = socket != null && (text.startsWith("铭刻 · ") || text.startsWith("Imprint · "));
            if (imprint) text = text.substring(text.indexOf(" · ") + 3);
            for (var affix : rolled) {
                if (imprint && !socket.isEmpty() && !affix.id().equals(socket)) continue;
                String value = affix.legacyAmount(text);
                if (value != null) return affixLine(affix, value).copy().setStyle(line.getStyle());
            }
        }
        return line;
    }

    /** The previous codex stored only the item's name and visible lore. Resolve its exact tooltip lines once. */
    public static List<String> legacyAffixes(ServerPlayer player, ItemStack sample) {
        var profile = PROFILES.get(player).forItem(sample);
        if (profile == null) return List.of();
        var tables = TABLES.get(player);
        var table = tables.rules().get(profile.rules());
        if (table == null) return List.of();
        var eligible = table.affixes().stream().filter(a -> a.groups().contains(profile.group())).toList();
        var found = new LinkedHashSet<String>();
        for (var lore : sample.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines()) {
            var effect = normalizeAffixLine(lore, eligible, "");
            String line = effect.getString();
            var matches = eligible.stream().filter(a -> a.matchesLegacyLine(line)
                    || effect.getContents() instanceof TranslatableContents translated
                        && switch (translated.getKey()) {
                            case "endless.gear.socket.fire" -> a.id().equals("fire_damage");
                            case "endless.gear.socket.ward" -> a.id().equals("fire_ward_percent");
                            default -> translated.getKey().equals("endless.gear.affix." + a.id());
                        }).toList();
            if (matches.size() == 1) {
                found.add(tables.entries().get(affixKey(profile.rules(), matches.getFirst().id())).key());
            }
        }
        return List.copyOf(found);
    }

    public static boolean activeIn(ItemStack stack, EquipmentSlot slot) {
        var data = GemSockets.data(stack);
        return data != null && slot.getName().equals(data.getStringOr("slot", ""));
    }

    public static ItemStack roll(ServerPlayer player, ItemStack stack, SplittableRandom random, String source) {
        return roll(player, stack, random, source, "",0);
    }

    static ItemStack startingItem(ServerPlayer player, ItemStack template, SplittableRandom random) {
        var base = isRolled(template) ? rerollTemplate(player, template) : template.copy();
        var custom = base.get(DataComponents.CUSTOM_DATA);
        if (custom != null && custom.contains(GemSockets.NATURAL))
            CustomData.update(DataComponents.CUSTOM_DATA, base, tag -> tag.remove(GemSockets.NATURAL));
        if (base.isEnchanted() && PROFILES.get(player).forItem(base) != null)
            base.set(DataComponents.ENCHANTMENTS, net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        return roll(player, base, random, "starter", "common", 1);
    }

    public static ItemStack rollUnique(ServerPlayer player, ItemStack stack, SplittableRandom random, String source) {
        return roll(player, stack, random, source, "unique",0);
    }

    public static ItemStack adminRoll(ServerPlayer player, ItemStack template, SplittableRandom random, String quality) {
        var base = isRolled(template) ? rerollTemplate(player, template) : template;
        return adminRoll(player, base, random, quality, 0, "");
    }

    public static ItemStack adminRerollHeld(ServerPlayer player, ItemStack original, SplittableRandom random,
                                            int tier, String quality) {
        return adminRerollHeld(player, original, random, tier, quality, null);
    }

    public static ItemStack adminRerollHeld(ServerPlayer player, ItemStack original, SplittableRandom random,
                                            int tier, String quality, Integer sockets) {
        if (tier < 0 || tier > 10) throw new UiText.Failure("admin_tier");
        if (original.getCount() != 1) throw new UiText.Failure("admin_item");
        int installedTier = GemSockets.highestInstalled(original);
        int minimumTier = Math.max(1, installedTier);
        if (minimumTier > 10 || tier != 0 && tier < minimumTier) throw new UiText.Failure("admin_gem_tier", minimumTier);
        var base = rerollTemplate(player, original);
        int rolledTier = tier == 0 ? random.nextInt(minimumTier, 11) : tier;
        var result = restoreWork(player, original, adminRoll(player, base, random, quality, rolledTier, retainedImprint(original)));
        if (sockets != null) GemSockets.resize(original, result, sockets);
        else if (installedTier > 0) GemSockets.preserve(original, result);
        return result;
    }

    private static ItemStack adminRoll(ServerPlayer player, ItemStack base, SplittableRandom random, String quality, int tier, String retainedImprint) {
        if (base.isEmpty() || base.getMaxStackSize() != 1 || PROFILES.get(player).forItem(base) == null)
            throw new UiText.Failure("admin_item");
        if (quality == null || quality.equals("random")) quality = "";
        if (!quality.isEmpty() && !java.util.Set.of("common", "fine", "rare", "epic", "unique").contains(quality))
            throw new UiText.Failure("admin_quality");
        var result = roll(player, base.copyWithCount(1), random, "admin", quality, tier, retainedImprint);
        if (!isRolled(result)) throw new UiText.Failure("admin_item");
        return result;
    }

    public static int tier(ItemStack stack) { return isRolled(stack) ? Math.max(1,read(stack).getIntOr("tier", 0)) : 1; }
    static ItemStack roll(ServerPlayer player, ItemStack template, SplittableRandom random, String source, String fixed, int preservedTier) {
        return roll(player,template,random,source,fixed,preservedTier,"");
    }
    private static String retainedImprint(ItemStack original) {
        var data = read(original);
        return data.getBooleanOr("socket",false) ? data.getStringOr("socket_stat",defaultImprint(data)) : "";
    }
    private static ItemStack roll(ServerPlayer player, ItemStack template, SplittableRandom random, String source, String fixed, int preservedTier, String retainedImprint) {
        ItemStack stack = template.copy();
        if (stack.isEmpty() || stack.getMaxStackSize() != 1 || isRolled(stack)) return stack;
        var profile = PROFILES.get(player).forItem(stack);
        if (profile == null) return stack;
        var table = TABLES.get(player).rules().get(profile.rules());
        if (table == null) return stack;
        EquipmentSlot slot = profile.slot().orElseGet(() -> switch (profile.group()) {
            case "shield" -> EquipmentSlot.OFFHAND;
            case "armor" -> armorSlot(stack);
            default -> EquipmentSlot.MAINHAND;
        });
        if (slot == null) return stack;

        var run=RunRelics.run(player);
        int tier=preservedTier>0 ? preservedTier : run==null ? 1 : run.tierAt(run.depth());
        double better=run==null ? 0 : (tier-1)*.08+DifficultyScaling.qualityWeightBonus(run.difficulty())+Talents.lootBonus(player);
        boolean starter = source.equals("starter");
        boolean stormUnique = !starter && StormWeapons.unique(stack);
        String requestedQuality = stormUnique ? "unique" : fixed;
        boolean atLeastFine = !starter && (stack.is(ArsenalItems.RIFT_BOW.get()) || stack.is(ArsenalItems.STORM_PIKE.get()));
        var quality = !requestedQuality.isEmpty() ? table.tiers().stream().filter(t -> t.id().equals(requestedQuality)).findFirst().orElseThrow()
                : weighted(table.tiers(), t -> (int)Math.min(Integer.MAX_VALUE, Math.round(100.0*t.weight(source)*
                        (t.id().equals("unique")||t.id().equals("epic")||t.id().equals("rare") ? 1+better : 1))), random);
        if (atLeastFine && quality.id().equals("common")) quality = table.tiers().stream().filter(t -> t.id().equals("fine")).findFirst().orElseThrow();
        var data = new CompoundTag();
        var stats = new CompoundTag();
        data.putBoolean("limited_affixes",true);
        data.putString("quality", quality.id());
        data.putBoolean(LinkedAffixRolls.RANGES_SAVED, true);
        data.putInt("tier",tier);
        data.put("template",SavedStacks.save(player,template.copyWithCount(1)));
        data.putString("rules", profile.rules().toString());
        data.putString("group", profile.group());
        data.putString("slot", slot.getName());
        data.put("stats", stats);
        var lines = new ArrayList<Component>();
        if (profile.group().equals("melee") || profile.group().equals("ranged"))
            table.weaponDamageMultipliers().ifPresent(curve -> data.putDouble("weapon_damage_multiplier", curve.get(Math.clamp(tier, 1, 10) - 1)));
        var modifiers = rollBase(stack, slot, profile, data, stats, random, lines);

        var pool = table.affixes().stream().filter(a -> a.groups().contains(profile.group())).toList();
        var affixes = chooseAffixes(pool, quality, random, !stormUnique, stack, retainedImprint);
        var names = new ArrayList<Component>();
        var values = new CompoundTag();
        var sections = new CompoundTag();
        data.put(AFFIX_SECTIONS, sections);
        var labels = new CompoundTag();
        data.put(AFFIX_LABELS, labels);
        int special = 0;
        boolean linked = AffixLink.enabled(player);
        for (var affix : affixes) {
            if (affix.type().equals("regular")) names.add(affix.namePrefix(profile.rules()));
            else labels.store(Integer.toString(lines.size()), net.minecraft.network.chat.ComponentSerialization.CODEC, affix.tooltipName(profile.rules()));
            var sample = LinkedAffixRolls.sample(affix, tier, random);
            double amount = sample.amount(linked);
            stats.putDouble(affix.id(), amount);
            if (affix.type().equals("ability")) {
                data.putString("ability", affix.id());
            } else {
                values.putDouble(affix.id(), amount);
                if (affix.type().equals("special")) special++;
            }
            if (affix.attribute().isPresent()) {
                var id = Identifier.fromNamespaceAndPath("endless", "gear_affix/" + affix.id() + "/" + slot.getName());
                modifiers = modifiers.withModifierAdded(affix.attribute().get(), new AttributeModifier(id, amount, ADD),
                        EquipmentSlotGroup.bySlot(slot));
            }
            var visible = line(affixLine(affix, amount), StormWeapons.electricAffix(affix.id()) ? StormWeapons.COLOR : quality.color().getValue());
            LinkedAffixRolls.record(data, affix, sample, linked, lines.size(), visible, false);
            sections.putString(Integer.toString(lines.size()), affix.type());
            lines.add(visible);
        }
        data.put("affixes", values);
        data.putInt("special_count", special);
        if (!starter) GemSockets.roll(player, stack, profile.group(), data, random);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, modifiers);
        colorItemName(stack, quality.color());
        GearNames.append(stack, names);
        lines.addAll(stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        stack.set(DataComponents.LORE, new ItemLore(List.copyOf(lines.subList(0, Math.min(lines.size(), ItemLore.MAX_LINES)))));
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.put(DATA, data));
        return stack;
    }

    static void colorItemName(ItemStack stack, TextColor color) {
        var name = stack.get(DataComponents.ITEM_NAME);
        if (name != null) stack.set(DataComponents.ITEM_NAME, name.copy().withStyle(style -> style.withColor(color)));
    }

    private record WeaponBase(double damage, Identifier damageId, double speed, Identifier speedId) {
        static WeaponBase of(ItemAttributeModifiers mods, EquipmentSlot slot, boolean melee) {
            if (!melee) return new WeaponBase(6, null, 0, null);
            var damageId = baseId(mods, Attributes.ATTACK_DAMAGE, Item.BASE_ATTACK_DAMAGE_ID, slot);
            var speedId = baseId(mods, Attributes.ATTACK_SPEED, Item.BASE_ATTACK_SPEED_ID, slot);
            return new WeaponBase(1 + amount(mods, Attributes.ATTACK_DAMAGE, damageId), damageId,
                    4 + amount(mods, Attributes.ATTACK_SPEED, speedId), speedId);
        }

        double attackSpeed(double offset) {
            return GearRules.round(Math.max(0.1, speed + offset));
        }

        void saveRanges(CompoundTag roll, GearRules.Profile profile) {
            var ranges = new CompoundTag();
            double scale = damageMultiplier(roll);
            double spreadScale = roll.getDoubleOr("weapon_damage_multiplier", 1);
            ranges.putDouble("damage_min", profile.minWeaponDamage(damage, scale, spreadScale));
            ranges.putDouble("damage_max", profile.maxWeaponDamage(damage, scale, spreadScale));
            if (speedId != null) {
                ranges.putDouble("speed_min", attackSpeed(profile.speed().atPercentile(0)));
                ranges.putDouble("speed_max", attackSpeed(profile.speed().atPercentile(1)));
            }
            roll.put(BASE_RANGES, ranges);
        }
    }

    private static double damageMultiplier(CompoundTag roll) {
        return roll.getDoubleOr("weapon_damage_multiplier", 1 + .18 * (roll.getIntOr("tier", 1) - 1));
    }

    static boolean restoreWeaponRanges(ServerPlayer player, CompoundTag roll) {
        if (roll.contains(BASE_RANGES) || !roll.contains("weapon_damage")) return false;
        var template = SavedStacks.decode(player, roll.get("template"));
        var profile = template.isEmpty() ? null : PROFILES.get(player).forItem(template);
        String group = roll.getStringOr("group", "");
        var slot = EquipmentSlot.CODEC.byName(roll.getStringOr("slot", "mainhand"));
        if (profile == null || slot == null || !profile.group().equals(group)
                || !(group.equals("melee") || group.equals("ranged"))) return false;
        WeaponBase.of(modifiers(template), slot, group.equals("melee")).saveRanges(roll, profile);
        return true;
    }

    private static ItemAttributeModifiers rollBase(ItemStack stack, EquipmentSlot slot, GearRules.Profile profile,
                                                  CompoundTag data, CompoundTag stats, SplittableRandom random, List<Component> lines) {
        var mods = modifiers(stack);
        String group = profile.group();
        if (group.equals("melee") || group.equals("ranged")) {
            boolean melee = group.equals("melee");
            var base = WeaponBase.of(mods, slot, melee);
            base.saveRanges(data, profile);
            double damage = profile.rollWeaponDamage(base.damage(), damageMultiplier(data), data.getDoubleOr("weapon_damage_multiplier", 1), random);
            data.putDouble("weapon_damage", damage);
            lines.add(damageLine(damage, 0));
            if (melee) {
                double speed = base.attackSpeed(profile.speed().sample(random));
                stats.putDouble("attack_speed", speed);
                data.putString("damage_modifier", base.damageId().toString());
                data.putString("speed_modifier", base.speedId().toString());
                lines.add(speedLine(speed));
                mods = set(mods, Attributes.ATTACK_DAMAGE, base.damageId(), damage - 1, slot);
                mods = set(mods, Attributes.ATTACK_SPEED, base.speedId(), speed - 4, slot);
            }
        } else if (group.equals("armor")) {
            var base = mods.modifiers().stream().filter(e -> e.attribute().equals(Attributes.ARMOR)
                    && e.slot().test(slot) && e.modifier().operation() == ADD).findFirst();
            var armorId = base.map(e -> e.modifier().id())
                    .orElseGet(() -> Identifier.fromNamespaceAndPath("endless", "gear_armor/" + slot.getName()));
            double armor = GearRules.round(Math.max(0, amount(mods, Attributes.ARMOR, armorId) + profile.armor().sample(random)
                    + .35*(data.getIntOr("tier", 0)-1)));
            mods = set(mods, Attributes.ARMOR, armorId, armor, slot);
            data.putString("armor_modifier", armorId.toString());
            stats.putDouble("armor", armor);
            lines.add(line(Component.translatable("endless.gear.armor", number(armor)), BASE_COLOR));
        }
        ExpeditionEquipment.removeWear(stack);
        return mods;
    }

    private static List<GearRules.Affix> chooseAffixes(List<GearRules.Affix> pool, GearRules.Tier tier,
            SplittableRandom random, boolean freeUnique, ItemStack stack, String retainedImprint) {
        var result = new ArrayList<GearRules.Affix>();
        if (tier.id().equals("common")) return result;
        boolean freeSpecial = pool.stream().noneMatch(a -> a.id().equals(retainedImprint) && a.type().equals("special"));
        var eligible = new ArrayList<>(pool.stream().filter(a -> switch (a.type()) {
            case "regular" -> true;
            case "unique" -> freeUnique && (!a.id().equals("rift_shot") || stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem);
            case "special" -> freeSpecial && !tier.id().equals("fine");
            default -> false;
        }).toList());
        String fixed = stack.is(ArsenalItems.RIFT_BOW.get()) ? "rift_shot" :
                (stack.is(ArsenalItems.STORM_PIKE.get()) || stack.is(ArsenalItems.THUNDERSPINE.get()) && random.nextDouble() < .7) ? "stormforge" : "";
        eligible.stream().filter(a -> a.id().equals(fixed)).findFirst().ifPresent(result::add);
        if (!result.isEmpty()) eligible.removeIf(a -> a.type().equals("unique"));
        int remaining = random.nextInt(tier.minAffixes(), tier.maxAffixes()+1);
        if (tier.countRegularOnly()) {
            // A preserved ordinary engraving already supplies one distinct ordinary stat.
            if (eligible.removeIf(a -> a.type().equals("regular") && a.id().equals(retainedImprint))) remaining--;
        } else {
            remaining -= result.size();
        }
        boolean needSpecial = freeSpecial && tier.minSpecial() > 0;
        while ((needSpecial || remaining > 0) && !eligible.isEmpty()) {
            var choices = needSpecial ? eligible.stream().filter(a -> a.type().equals("special")).toList() : eligible;
            if (choices.isEmpty()) break;
            var pick = weighted(choices, a -> a.weight() * (a.id().equals("stormforge") && StormWeapons.themed(stack) ? 18 : 1), random);
            result.add(pick);
            if (!tier.countRegularOnly() || pick.type().equals("regular")) remaining--;
            eligible.remove(pick);
            if (!pick.type().equals("regular")) eligible.removeIf(a -> a.type().equals(pick.type()));
            needSpecial = false;
        }
        if (freeUnique && tier.id().equals("unique") && result.stream().noneMatch(a -> a.type().equals("unique"))) {
            // Some equipment groups have no compatible signature effect.
            var powers = eligible.stream().filter(a -> a.type().equals("unique")).toList();
            if (powers.isEmpty()) powers = pool.stream().filter(a -> a.type().equals("ability")).toList();
            if (!powers.isEmpty()) result.add(weighted(powers, GearRules.Affix::weight, random));
        }
        return result;
    }

    private static <T> T weighted(List<T> values, ToIntFunction<T> weights, SplittableRandom random) {
        long ticket = random.nextLong(values.stream().mapToLong(weights::applyAsInt).sum());
        for (T value : values) {
            ticket -= weights.applyAsInt(value);
            if (ticket < 0) return value;
        }
        throw new IllegalStateException("Empty gear roll");
    }

    public static Optional<ItemStack> sharpen(ItemStack original) {
        if (!group(original).equals("melee") || !(quality(original).equals("common") || quality(original).equals("fine"))) return Optional.empty();
        return smithUpgrade(original);
    }

    public static Optional<ItemStack> smithUpgrade(ItemStack original) {
        return smithUpgrade(original,3);
    }
    public static Optional<ItemStack> smithUpgrade(ServerPlayer player,ItemStack original) {
        var run=RunRelics.run(player);
        return smithUpgrade(original,run!=null && run.mode().equals("random_gear") ? 3*run.tierAt(run.depth()) : 3);
    }
    private static Optional<ItemStack> smithUpgrade(ItemStack original,int cap) {
        if (!isRolled(original)) return Optional.empty();
        var data = read(original);
        int rank = data.getIntOr("upgrades", 0);
        if (rank>=cap) return Optional.empty();
        var group = data.getStringOr("group", "");
        if (group.equals("melee") || group.equals("ranged"))
            return Optional.of(withWeaponDamage(original, data, GearRules.round(weaponDamage(data) + 1), rank + 1));

        var result = original.copy();
        data.putInt("upgrades", rank + 1);
        var slot = EquipmentSlot.byName(data.getStringOr("slot", ""));
        var id = Identifier.fromNamespaceAndPath("endless", "forge_armor/" + slot.getName());
        result.set(DataComponents.ATTRIBUTE_MODIFIERS, set(modifiers(result), Attributes.ARMOR, id, rank + 1, slot));
        var lines = new ArrayList<>(result.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        var armorLine = line(Component.translatable("endless.gear.reinforced_armor", rank + 1), BASE_COLOR);
        if (rank > 0) replaceBaseLine(lines, "endless.gear.reinforced_armor", "endless.gear.reinforced_armor",
                "强化护甲  +" + rank, armorLine, lines.size());
        else if (lines.size() < ItemLore.MAX_LINES) lines.add(armorLine);
        result.set(DataComponents.LORE, new ItemLore(List.copyOf(lines)));
        CustomData.update(DataComponents.CUSTOM_DATA, result, root -> root.put(DATA, data));
        return Optional.of(result);
    }

    static ItemStack normalizeWeaponDamage(ItemStack original) {
        if (!isRolled(original)) return original;
        var data = read(original);
        if (data.contains("weapon_damage") || !data.getCompoundOrEmpty("stats").contains("damage_min")) return original;
        return withWeaponDamage(original, data, weaponDamage(data), data.getIntOr("upgrades", 0));
    }

    private static ItemStack withWeaponDamage(ItemStack original, CompoundTag data, double damage, int rank) {
        var result = original.copy();
        var stats = data.getCompoundOrEmpty("stats");
        boolean melee = data.getStringOr("group", "").equals("melee");
        var lines = new ArrayList<>(result.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        int oldRank = data.getIntOr("upgrades", 0);
        var oldRange = (melee ? "基础伤害  " : "满弦伤害  ") + number(stats.getDoubleOr("damage_min", 0))
                + "–" + number(stats.getDoubleOr("damage_max", 0)) + (oldRank > 0 ? "  [强化 +" + oldRank + "]" : "");
        replaceBaseLine(lines, "endless.gear.attack_damage", melee ? "endless.gear.damage" : "endless.gear.ranged_damage",
                oldRange, damageLine(damage, rank), 0);
        if (melee) {
            var slot = EquipmentSlot.CODEC.byName(data.getStringOr("slot", "mainhand"));
            if (slot == null) slot = EquipmentSlot.MAINHAND;
            var mods = modifiers(result);
            var damageId = Identifier.tryParse(data.getStringOr("damage_modifier", ""));
            if (damageId == null || !data.contains("damage_modifier"))
                damageId = baseId(mods, Attributes.ATTACK_DAMAGE, Item.BASE_ATTACK_DAMAGE_ID, slot);
            var speedId = baseId(mods, Attributes.ATTACK_SPEED, Item.BASE_ATTACK_SPEED_ID, slot);
            data.putString("damage_modifier", damageId.toString());
            data.putString("speed_modifier", speedId.toString());
            result.set(DataComponents.ATTRIBUTE_MODIFIERS, set(mods, Attributes.ATTACK_DAMAGE, damageId, damage - 1, slot));
            if (stats.contains("attack_speed")) {
                double speed = stats.getDoubleOr("attack_speed", 0);
                replaceBaseLine(lines, "endless.gear.speed", "endless.gear.speed", "基础攻速  " + number(speed), speedLine(speed), 1);
            }
        }
        stats.remove("damage_min");
        stats.remove("damage_max");
        data.putDouble("weapon_damage", damage);
        data.putInt("upgrades", rank);
        result.set(DataComponents.LORE, new ItemLore(List.copyOf(lines)));
        CustomData.update(DataComponents.CUSTOM_DATA, result, root -> root.put(DATA, data));
        return result;
    }

    private static void replaceBaseLine(List<Component> lines, String key, String oldKey, String oldLiteral,
                                        Component replacement, int defaultIndex) {
        for (int i = 0; i < lines.size(); i++) {
            var text = lines.get(i);
            if (text.getContents() instanceof TranslatableContents t && (t.getKey().equals(key) || t.getKey().equals(oldKey))
                    || text.getContents() instanceof PlainTextContents literal && literal.text().equals(oldLiteral) && text.getSiblings().isEmpty()) {
                lines.set(i, replacement);
                return;
            }
        }
        if (lines.size() < ItemLore.MAX_LINES) lines.add(Math.min(defaultIndex, lines.size()), replacement);
    }

    public static ItemStack reforge(ServerPlayer p,ItemStack original,SplittableRandom random) {
        if (!isRolled(original)) throw new IllegalStateException("只能重铸局内装备");
        var result=roll(p,rerollTemplate(p, original),random,"craft",quality(original),tier(original),retainedImprint(original));
        if (!isRolled(result)) throw new IllegalStateException("装备配置已变更");
        result = restoreWork(p, original, result);
        GemSockets.preserve(original, result);
        return result;
    }

    /** Strip the previous roll, keeping later player edits such as enchantments, trims and repair cost. */
    private static ItemStack rerollTemplate(ServerPlayer player, ItemStack original) {
        if (original.isEmpty()) return ItemStack.EMPTY;
        original = LegacyRewardItems.upgrade(player, original);
        var base = original.copyWithCount(1);
        if (isRolled(original)) {
            var template = SavedStacks.read(player, read(original).get("template"));
            if (!template.is(original.getItem())) template = original.getItem().getDefaultInstance();
            base.copyFrom(DataComponents.ATTRIBUTE_MODIFIERS, template);
            base.copyFrom(DataComponents.MAX_DAMAGE, template);
            base.copyFrom(DataComponents.LORE, template);
            base.copyFrom(DataComponents.ITEM_NAME, template);
            CustomData.update(DataComponents.CUSTOM_DATA, base, tag -> tag.remove(DATA));
        }
        if (base.isDamageableItem()) base.setDamageValue(0);
        var custom = base.get(DataComponents.CUSTOM_DATA);
        if (custom != null && custom.contains(GemSockets.NATURAL))
            CustomData.update(DataComponents.CUSTOM_DATA, base, tag -> tag.remove(GemSockets.NATURAL));
        return base;
    }

    private static ItemStack restoreWork(ServerPlayer player, ItemStack original, ItemStack result) {
        StaffSpells.restore(original, result);
        original = LinkedAffixRolls.reconcile(player, original);
        var old = read(original);
        int rank=Math.clamp(old.getIntOr("upgrades", 0),0,30);
        for (int i=0;i<rank;i++) result=smithUpgrade(result,rank).orElse(result);
        if (old.getBooleanOr("socket", false)) {
            var description = old.contains("socket_component")
                    ? net.minecraft.network.chat.ComponentSerialization.CODEC.parse(NbtOps.INSTANCE,old.get("socket_component"))
                        .result().orElseGet(() -> UiText.literal(old.getStringOr("socket_lore", "")))
                    : UiText.literal(old.getStringOr("socket_lore", ""));
            description = normalizeAffixLine(description, savedAffixes(player, original, old), old.getStringOr("socket_stat", ""));
            String effect = old.getStringOr("socket_stat", "");
            double amount = old.getDoubleOr("socket_amount", 0.0);
            var entry = LinkedAffixRolls.imprint(old);
            boolean linked = AffixLink.enabled(player);
            if (entry != null && !entry.getBooleanOr(LinkedAffixRolls.RANGE_ONLY, false) && tier(result) != tier(original)) {
                var definition = savedAffixes(player, original, old).stream().filter(a -> a.id().equals(effect)).findFirst();
                if (definition.isPresent()) {
                    var affix = definition.get();
                    var range = affix.rangeAt(tier(result));
                    double draw = entry.getDoubleOr("draw", 0);
                    var sample = new LinkedAffixRolls.Sample(entry.getDoubleOr("base", amount), range.atDraw(draw), range, draw);
                    amount = sample.amount(linked);
                    description = affixLine(affix, amount);
                    var updatedEntry = LinkedAffixRolls.snapshot(affix, sample, linked, line(description, 0xeeaa64), true);
                    if (entry.contains("base_min") && entry.contains("base_max")) {
                        updatedEntry.putDouble("base_min", entry.getDoubleOr("base_min", 0));
                        updatedEntry.putDouble("base_max", entry.getDoubleOr("base_max", 0));
                    } else {
                        updatedEntry.remove("base_min");
                        updatedEntry.remove("base_max");
                    }
                    entry = updatedEntry;
                }
            }
            boolean special = savedAffixes(player, original, old).stream().anyMatch(a -> a.id().equals(effect) && a.type().equals("special"));
            result=(old.contains("socket_stat") ? socket(result,effect,amount,description,entry,linked,
                    prefixFor(player, original, effect),special) : socket(player, result)).orElse(result);
        }
        if (result.isDamageableItem()) result.setDamageValue(Math.min(original.getDamageValue(),result.getMaxDamage()-1));
        return result;
    }
    private static String defaultImprint(CompoundTag roll) {
        String group = roll.getStringOr("group", "");
        return group.equals("melee") || group.equals("ranged") ? "shock_flat" : "guard_percent";
    }

    private static Component prefixFor(ServerPlayer player, ItemStack item, String effect) {
        var rules = rulesOf(player, item, read(item));
        var table = rules == null ? null : TABLES.get(player).rules().get(rules);
        if (table != null) {
            for (var affix : table.affixes()) {
                if (affix.id().equals(effect)) return affix.type().equals("special") ? affix.tooltipName(rules) : affix.namePrefix(rules);
            }
        }
        return GearRules.Affix.builtInNamePrefix(effect);
    }

    public static Optional<ItemStack> socket(ItemStack original) {
        var roll = read(original);
        String effect = defaultImprint(roll);
        return elementalImprint(original, effect, GearRules.Affix.builtInNamePrefix(effect),false);
    }

    static Optional<ItemStack> socket(ServerPlayer player, ItemStack original) {
        String effect = defaultImprint(read(original));
        var data = read(original);
        var rules = rulesOf(player,original,data);
        var table = rules==null ? null : TABLES.get(player).rules().get(rules);
        boolean special = table!=null && table.affixes().stream().anyMatch(a -> a.id().equals(effect) && a.type().equals("special"));
        return elementalImprint(normalizeAffixName(player, original), effect, prefixFor(player, original, effect),special);
    }

    private static Optional<ItemStack> elementalImprint(ItemStack original, String effect, Component prefix, boolean special) {
        int amount = effect.equals("shock_flat") ? 2 : 10;
        return socket(original, effect, amount, Component.translatable("endless.gear.affix." + effect, amount),
                null, false, prefix, special);
    }
    public static Optional<ItemStack> imprint(ServerPlayer player,ItemStack original,SplittableRandom random) {
        original = applyAffixLimits(player,normalizeAffixName(player, LinkedAffixRolls.reconcile(player, original)));
        if (!isRolled(original) || read(original).getBooleanOr("socket", false)) return Optional.empty();
        var id=Identifier.tryParse(read(original).getStringOr("rules", ""));
        var table=id==null ? null : TABLES.get(player).rules().get(id);
        if(table==null)return Optional.empty();
        String group = group(original);
        var existing=read(original).getCompoundOrEmpty("stats");
        if (table.affixes().stream().anyMatch(a -> a.type().equals("special") && existing.contains(a.id()))) return Optional.empty();
        var pool=table.affixes().stream().filter(a->a.type().equals("special") && a.attribute().isEmpty()
                && !(StormWeapons.single(a.id()) && existing.contains(a.id()))
                && !(a.id().equals("afterglow") && existing.contains("arc_tail"))
                && !(a.id().equals("arc_tail") && existing.contains("afterglow"))
                && a.groups().contains(group)).toList();
        if(pool.isEmpty())return Optional.empty();
        var affix=weighted(pool,GearRules.Affix::weight,random);
        boolean linked = AffixLink.enabled(player);
        var sample = LinkedAffixRolls.sample(affix, tier(original), random);
        double amount = sample.amount(linked);
        var description = affixLine(affix,amount);
        var entry = StormWeapons.flag(affix.id()) ? null : LinkedAffixRolls.snapshot(affix, sample, linked,
                line(description, StormWeapons.electricAffix(affix.id())?StormWeapons.COLOR:0xeeaa64), true);
        return socket(original,affix.id(),amount,description,entry,linked,affix.tooltipName(id),true);
    }
    private static Optional<ItemStack> socket(ItemStack original,String effect,double amount,Component description,
                                              CompoundTag linkedEntry, boolean linked, Component prefix, boolean special) {
        if (!isRolled(original) || read(original).getBooleanOr("socket", false)) return Optional.empty();
        var result=original.copy();
        var data=read(original).copy();
        if (special && data.getIntOr("special_count",0)>0) return Optional.empty();
        if (special) data.putInt("special_count",1);
        var stats=data.getCompoundOrEmpty("stats");
        if (!special && prefix != null && !stats.contains(effect)) GearNames.append(result, List.of(prefix));
        stats.putDouble(effect,GearRules.round(stats.getDoubleOr(effect, 0.0)+amount));
        if (data.contains("affixes")) data.getCompoundOrEmpty("affixes").putDouble(effect,stats.getDoubleOr(effect, 0.0));
        data.putBoolean("socket",true);
        data.putString("socket_stat",effect);
        data.putDouble("socket_amount",amount);
        data.put("socket_component",net.minecraft.network.chat.ComponentSerialization.CODEC.encodeStart(NbtOps.INSTANCE,description).getOrThrow());
        var lore=result.getOrDefault(DataComponents.LORE,ItemLore.EMPTY);
        if (linkedEntry != null) LinkedAffixRolls.append(data, linkedEntry.copy(),
                lore.lines().size() < ItemLore.MAX_LINES ? lore.lines().size() : -1, linked);
        if(lore.lines().size()<ItemLore.MAX_LINES) {
            if (special && prefix != null && data.contains(AFFIX_LABELS)) data.getCompoundOrEmpty(AFFIX_LABELS)
                    .store(Integer.toString(lore.lines().size()), net.minecraft.network.chat.ComponentSerialization.CODEC, prefix);
            if (data.contains(AFFIX_SECTIONS)) data.getCompoundOrEmpty(AFFIX_SECTIONS)
                    .putString(Integer.toString(lore.lines().size()), special ? "special" : "regular");
            result.set(DataComponents.LORE,lore.withLineAdded(
                    line(description,StormWeapons.electricAffix(effect)?StormWeapons.COLOR:0xeeaa64)));
        }
        CustomData.update(DataComponents.CUSTOM_DATA,result,tag->tag.put(DATA,data));
        return Optional.of(result);
    }

    private static ItemAttributeModifiers modifiers(ItemStack stack) {
        var mods = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        return mods.modifiers().isEmpty() ? stack.getItem().getDefaultAttributeModifiers(stack) : mods;
    }

    private static double amount(ItemAttributeModifiers mods, Holder<Attribute> attribute, Identifier id) {
        return mods.modifiers().stream().filter(e -> e.matches(attribute, id) && e.modifier().operation() == ADD)
                .mapToDouble(e -> e.modifier().amount()).sum();
    }

    private static Identifier baseId(ItemAttributeModifiers mods, Holder<Attribute> attribute,
                                           Identifier vanilla, EquipmentSlot slot) {
        var matching = mods.modifiers().stream().filter(e -> e.attribute().equals(attribute)
                && e.slot().test(slot) && e.modifier().operation() == ADD).toList();
        if (matching.stream().anyMatch(e -> e.modifier().is(vanilla)) || matching.isEmpty()) return vanilla;
        return matching.getFirst().modifier().id();
    }

    private static ItemAttributeModifiers set(ItemAttributeModifiers mods, Holder<Attribute> attribute,
                                             Identifier id, double amount, EquipmentSlot slot) {
        return mods.withModifierAdded(attribute, new AttributeModifier(id, amount, ADD), EquipmentSlotGroup.bySlot(slot));
    }

    static Component damageLine(double damage, int rank) {
        var text = Component.translatable("endless.gear.attack_damage", number(damage));
        if (rank > 0) text.append(Component.translatable("endless.gear.enhancement",rank));
        return line(text, BASE_COLOR);
    }

    static Component speedLine(double speed) {
        return line(Component.translatable("endless.gear.speed", number(speed)), BASE_COLOR);
    }

    static Component affixLine(GearRules.Affix affix, double amount) {
        return affixLine(affix, number(amount));
    }

    private static Component affixLine(GearRules.Affix affix, String amount) {
        String text = affix.tooltipText();
        var pattern = text.replace("%","%%").replace("{}","%1$s");
        var value = UiText.data("endless.gear.affix."+affix.id(),pattern);
        if (value.getContents() instanceof TranslatableContents key)
            return Component.translatableWithFallback(key.getKey(),key.getFallback(),amount);
        return Component.literal(text.replace("{}",amount));
    }

    private static Component line(Component text, int color) {
        return text.copy().withStyle(style -> style.withColor(color).withItalic(false));
    }

    static String number(double value) { return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }
    private RolledGear() {}
}
