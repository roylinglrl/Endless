package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.math.BigDecimal;
import java.math.RoundingMode;
import dev.endless.ui.UiText;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.regex.Pattern;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;

final class GearRules {
    static final Set<String> GROUPS = Set.of("melee", "ranged", "armor", "shield");
    private static final Set<String> FAMILIES = Set.of("sword", "axe", "bow", "crossbow", "armor", "shield");
    private static final Set<String> TIERS = Set.of("common", "fine", "rare", "epic", "unique");
    private static final Set<String> EFFECTS = Set.of("guard_percent", "stormforge", "rift_shot", "arc_gap", "arc_tail", "afterglow", "first_contact",
            "capacity", "conduction", "dynamo", "backflow", "split_wire", "shock_flat", "shock_percent");

    /** Inclusive [min,max,step], sampled as integer ticks so labels and server numbers agree. */
    record Range(double min, double max, double step) {
        static final Range ZERO = new Range(0, 0, 1);
        static final Codec<Range> CODEC = Codec.DOUBLE.listOf().comapFlatMap(list -> {
            if (list.size() != 3) return DataResult.error(() -> "Expected [min,max,step]");
            var v = new Range(list.get(0), list.get(1), list.get(2));
            double ticks = (v.max - v.min) / v.step;
            if (!Double.isFinite(ticks) || Math.abs(v.min) > 1_000_000 || Math.abs(v.max) > 1_000_000
                    || v.max < v.min || v.step < 0.000001 || ticks > 10_000_000
                    || Math.abs(ticks - Math.rint(ticks)) > 0.000001)
                return DataResult.error(() -> "Invalid range or max is not a multiple of step above min");
            return DataResult.success(v);
        }, v -> List.of(v.min, v.max, v.step));

        double sample(SplittableRandom random) {
            return round(min + random.nextInt((int) Math.round((max - min) / step) + 1) * step);
        }

        double atPercentile(double fraction) {
            return round(min + Math.round(Math.clamp(fraction, 0, 1) * Math.round((max - min) / step)) * step);
        }

        double atDraw(double draw) {
            long steps = Math.round((max - min) / step);
            return round(min + Math.min(steps, (long)(Math.clamp(draw, 0, 1) * (steps + 1))) * step);
        }

        double percentile(double value) {
            return max > min ? Math.clamp((value - min) / (max - min), 0, 1) : 1;
        }
    }

    record Profile(String family, List<Identifier> items, Optional<EquipmentSlot> slot, Identifier rules,
                   Range damage, Range spread, Range speed, Range armor) {
        static final Codec<Profile> CODEC = RecordCodecBuilder.<Profile>create(i -> i.group(
                Codec.STRING.fieldOf("family").forGetter(Profile::family),
                Identifier.CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(Profile::items),
                EquipmentSlot.CODEC.optionalFieldOf("slot").forGetter(Profile::slot),
                Identifier.CODEC.optionalFieldOf("rules", Identifier.fromNamespaceAndPath("endless", "expedition")).forGetter(Profile::rules),
                Range.CODEC.optionalFieldOf("damage_offset", Range.ZERO).forGetter(Profile::damage),
                Range.CODEC.optionalFieldOf("damage_spread", Range.ZERO).forGetter(Profile::spread),
                Range.CODEC.optionalFieldOf("speed_offset", Range.ZERO).forGetter(Profile::speed),
                Range.CODEC.optionalFieldOf("armor_offset", Range.ZERO).forGetter(Profile::armor)
        ).apply(i, Profile::new)).validate(v -> FAMILIES.contains(v.family) && v.spread.min >= 0
                ? DataResult.success(v) : DataResult.error(() -> "Unknown family or invalid base range"));

        String group() {
            return switch (family) {
                case "sword", "axe" -> "melee";
                case "bow", "crossbow" -> "ranged";
                default -> family;
            };
        }

        double rollWeaponDamage(double base, double scale, double spreadScale, SplittableRandom random) {
            return damageBand(base, scale, spreadScale, damage.sample(random), spread.sample(random)).sample(random);
        }

        private static DamageBand damageBand(double base, double scale, double spreadScale, double offset, double spread) {
            double low = round(Math.max(1, (base + offset) * scale));
            double high = round(low + spread * spreadScale);
            long first = BigDecimal.valueOf(low).movePointRight(2).setScale(0, RoundingMode.CEILING).longValueExact();
            long last = BigDecimal.valueOf(high).movePointRight(2).setScale(0, RoundingMode.FLOOR).longValueExact();
            return new DamageBand(first, last, first > last ? midpointDamage(low, high) : 0);
        }

        double minWeaponDamage(double base, double scale, double spreadScale) {
            return damageBand(base, scale, spreadScale, damage.atPercentile(0), spread.atPercentile(0)).min();
        }

        double maxWeaponDamage(double base, double scale, double spreadScale) {
            return damageBand(base, scale, spreadScale, damage.atPercentile(1), spread.atPercentile(1)).max();
        }
    }

    private record DamageBand(long firstCent, long lastCent, double fallback) {
        double sample(SplittableRandom random) {
            return firstCent <= lastCent ? random.nextLong(firstCent, lastCent + 1) / 100.0 : fallback;
        }

        double min() { return firstCent <= lastCent ? firstCent / 100.0 : fallback; }
        double max() { return firstCent <= lastCent ? lastCent / 100.0 : fallback; }
    }

    record Tier(String id, String name, TextColor color, int weight, Map<String, Integer> sourceWeights,
                int minAffixes, int maxAffixes, int minSpecial, boolean countRegularOnly) {
        static final Codec<Tier> CODEC = RecordCodecBuilder.<Tier>create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Tier::id),
                Codec.STRING.fieldOf("name").forGetter(Tier::name),
                TextColor.CODEC.fieldOf("color").forGetter(Tier::color),
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("weight").forGetter(Tier::weight),
                Codec.unboundedMap(Codec.STRING, ExtraCodecs.NON_NEGATIVE_INT).optionalFieldOf("source_weights", Map.of()).forGetter(Tier::sourceWeights),
                Codec.intRange(0, 16).fieldOf("min_affixes").forGetter(Tier::minAffixes),
                Codec.intRange(0, 16).fieldOf("max_affixes").forGetter(Tier::maxAffixes),
                Codec.intRange(0, 16).xmap(n -> Math.min(n, 1), n -> n).optionalFieldOf("min_special", 0).forGetter(Tier::minSpecial),
                Codec.BOOL.optionalFieldOf("count_regular_only", false).forGetter(Tier::countRegularOnly)
        ).apply(i, Tier::new)).validate(t -> {
            if (t.name.isBlank() || t.minAffixes > t.maxAffixes || t.minSpecial > t.minAffixes)
                return DataResult.error(() -> "Invalid tier name or affix limits: " + t.id);
            boolean valid = switch (t.id) {
                case "common" -> t.maxAffixes == 0;
                case "fine" -> t.minAffixes == 1 && t.maxAffixes == 1 && t.minSpecial == 0 && !t.countRegularOnly;
                case "rare" -> t.minAffixes >= 1;
                case "epic", "unique" -> t.minAffixes >= 2 && t.minSpecial == 1;
                default -> false;
            };
            return valid ? DataResult.success(t) : DataResult.error(() -> "Affix guarantees violated for " + t.id);
        });

        int weight(String source) { return sourceWeights.getOrDefault(source, weight); }
    }

    record BookEntry(String name, String description, Identifier icon) {
        private static final Identifier DEFAULT_ICON = Identifier.withDefaultNamespace("enchanted_book");
        static final Codec<BookEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(BookEntry::name),
                Codec.STRING.fieldOf("description").forGetter(BookEntry::description),
                Identifier.CODEC.optionalFieldOf("icon", DEFAULT_ICON).forGetter(BookEntry::icon)
        ).apply(i, BookEntry::new));
    }

    record Affix(String id, String type, String text, List<String> groups, Range amount,
                 Optional<Holder<Attribute>> attribute, int weight, Optional<BookEntry> codex,
                 Optional<List<Range>> tierRanges, Optional<TextColor> color, Optional<String> prefix) {
        private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:\\.[0-9]+)?");
        // These English tooltips historically used names different from the codex.
        private static final Map<String, String> OLD_ENGLISH_NAMES = Map.of(
                "fleet", "Footwork", "steady", "Steadfast", "fire_damage", "Scorching",
                "leech", "Leech", "guard_percent", "Guard", "recovery", "Renewal");
        static final Codec<Affix> CODEC = RecordCodecBuilder.<Affix>create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Affix::id),
                Codec.STRING.fieldOf("type").forGetter(Affix::type),
                Codec.STRING.fieldOf("text").forGetter(Affix::text),
                Codec.STRING.listOf().fieldOf("groups").forGetter(Affix::groups),
                Range.CODEC.fieldOf("amount").forGetter(Affix::amount),
                Attribute.CODEC.optionalFieldOf("attribute").forGetter(Affix::attribute),
                ExtraCodecs.POSITIVE_INT.optionalFieldOf("weight", 1).forGetter(Affix::weight),
                BookEntry.CODEC.optionalFieldOf("codex").forGetter(Affix::codex),
                Range.CODEC.listOf(10, 10).optionalFieldOf("tier_ranges").forGetter(Affix::tierRanges),
                TextColor.CODEC.optionalFieldOf("color").forGetter(Affix::color),
                Codec.STRING.optionalFieldOf("name_prefix").forGetter(Affix::prefix)
        ).apply(i, Affix::new)).validate(a -> {
            if (!Set.of("regular", "special", "unique", "ability").contains(a.type) || !a.id.matches("[a-z0-9_]+")
                    || a.groups.isEmpty() || !GROUPS.containsAll(a.groups) || (!a.text.contains("{}") && a.amount.min != a.amount.max) || a.amount.min <= 0
                    || a.prefix.filter(String::isBlank).isPresent()
                    || a.tierRanges.stream().flatMap(List::stream).anyMatch(r -> r.min <= 0))
                return DataResult.error(() -> "Invalid affix " + a.id);
            if (a.attribute.isEmpty() && !EFFECTS.contains(a.id))
                return DataResult.error(() -> "No combat effect or attribute for " + a.id);
            if (a.attribute.isPresent() && (EFFECTS.contains(a.id) || Set.of("armor", "damage_min", "damage_max",
                    "attack_speed", "durability").contains(a.id)))
                return DataResult.error(() -> "Reserved stat key " + a.id);
            return DataResult.success(a);
        });

        Range rangeAt(int tier) {
            return tierRanges.map(r -> r.get(Math.clamp(tier, 1, 10) - 1)).orElse(amount);
        }

        boolean hasLinkedRoll() {
            return tierRanges.isPresent() || color.isPresent();
        }

        static Component builtInNamePrefix(String id) {
            String key = "endless.gear.prefix." + id;
            String fallback = UiText.bundledText(key, Locale.CHINESE);
            return fallback == null ? null : Component.translatableWithFallback(key, fallback);
        }

        Component namePrefix(Identifier rules) {
            if (prefix.isPresent()) return UiText.data("endless.gear.prefix." + id, prefix.get());
            String name = bookEntry().name();
            String standardName = UiText.bundledText("endless.codex.affix.endless.expedition." + id + ".name", Locale.CHINESE);
            var standard = builtInNamePrefix(id);
            if (standard != null && (codex.isEmpty() || name.equals(standardName))) return standard;
            if (name.equals(id) && attribute.isPresent()) return Component.translatable(attribute.get().value().getDescriptionId());
            return RolledGear.CodexAffix.text(rules + "/" + id, "name", name);
        }

        Component tooltipName(Identifier rules) {
            return RolledGear.CodexAffix.text(rules + "/" + id, "name", bookEntry().name());
        }

        BookEntry bookEntry() {
            var entry = codex.orElse(null);
            if (entry != null && !entry.name().isBlank() && !entry.name().contains("{}")
                    && !entry.description().contains("{}") && !NUMBER.matcher(entry.description()).find()) return entry;
            // Older packs may have only an item tooltip. Discard durations and rolled amounts in that fallback.
            var parts = text.replaceFirst("^专属\\s*·\\s*", "").split("\\s*·\\s*|[：:]", 2);
            String label = entry == null ? parts[0].strip() : entry.name();
            if (label.isBlank() || label.contains("{}") || NUMBER.matcher(label).find()) label = id;
            String effect = parts.length > 1 ? parts[1] : text;
            effect = effect.replaceAll("[（(][^()（）]*[0-9{}][^()（）]*[)）]", "")
                    .replaceAll("[+-]?\\{\\}(?:\\s*(?:%|％|秒|点))?", "").strip();
            if (NUMBER.matcher(effect).find()) effect = "";
            return new BookEntry(label, effect, entry == null ? BookEntry.DEFAULT_ICON : entry.icon());
        }

        private String builtInEffect(Locale language) {
            String value = UiText.bundledText("endless.gear.affix." + id, language);
            return value == null ? "" : value.replace("%1$s", "{}").replace("%%", "%");
        }

        private String oldPattern(String effect, Locale language) {
            if (type.equals("ability")) return (language.equals(Locale.ENGLISH) ? "Unique" : "专属") + " · " + effect;
            String name = UiText.bundledText("endless.codex.affix.endless.expedition." + id + ".name", language);
            if (language.equals(Locale.CHINESE) && id.equals("sharp")) name = "锋利";
            if (language.equals(Locale.ENGLISH)) name = OLD_ENGLISH_NAMES.getOrDefault(id, name);
            return name == null ? "" : name + " · " + effect;
        }

        String tooltipText() {
            String effect = builtInEffect(Locale.CHINESE);
            return !effect.isEmpty() && text.equals(oldPattern(effect, Locale.CHINESE)) ? effect : text;
        }

        String legacyAmount(String line) {
            String effect = builtInEffect(Locale.CHINESE);
            if (effect.isEmpty() || !tooltipText().equals(effect)) return null;
            String value = matchAmount(oldPattern(effect, Locale.CHINESE), line);
            return value != null ? value : matchAmount(oldPattern(builtInEffect(Locale.ENGLISH), Locale.ENGLISH), line);
        }

        boolean matchesLegacyLine(String line) {
            String current = tooltipText();
            return matchAmount(current, line) != null || legacyAmount(line) != null
                    || current.equals(builtInEffect(Locale.CHINESE)) && matchAmount(builtInEffect(Locale.ENGLISH), line) != null;
        }

        private static String matchAmount(String pattern, String line) {
            int hole = pattern.indexOf("{}");
            if (hole < 0 || !line.startsWith(pattern.substring(0, hole))) return null;
            var number = NUMBER.matcher(line).region(hole, line.length());
            return number.lookingAt() && pattern.replace("{}", number.group()).equals(line) ? number.group() : null;
        }
    }

    record Table(List<Tier> tiers, List<Affix> affixes, Optional<List<Double>> weaponDamageMultipliers) {
        static final Codec<Table> CODEC = RecordCodecBuilder.<Table>create(i -> i.group(
                Tier.CODEC.listOf().fieldOf("qualities").forGetter(Table::tiers),
                Affix.CODEC.listOf().fieldOf("affixes").forGetter(Table::affixes),
                Codec.doubleRange(0.01, 1000).listOf(10, 10).optionalFieldOf("weapon_damage_multipliers").forGetter(Table::weaponDamageMultipliers)
        ).apply(i, Table::new)).validate(t -> {
            var ids = new HashSet<String>();
            for (var a : t.affixes) if (!ids.add(a.id)) return DataResult.error(() -> "Duplicate affix " + a.id);
            ids.clear();
            for (var tier : t.tiers) if (!ids.add(tier.id)) return DataResult.error(() -> "Duplicate tier " + tier.id);
            if (!TIERS.equals(ids)) return DataResult.error(() -> "Expected all five quality tiers");
            var sources = new HashSet<String>();
            sources.add("");
            t.tiers.forEach(tier -> sources.addAll(tier.sourceWeights.keySet()));
            for (String source : sources) if (t.tiers.stream().noneMatch(tier -> tier.weight(source) > 0))
                return DataResult.error(() -> "All quality weights are zero for source " + source);
            for (String group : GROUPS) {
                var pool = t.affixes.stream().filter(a -> a.groups.contains(group)).toList();
                int regular = (int) pool.stream().filter(a -> a.type.equals("regular")).count();
                int special = (int) pool.stream().filter(a -> a.type.equals("special")).count();
                for (var tier : t.tiers) {
                    if (tier.countRegularOnly && tier.maxAffixes > regular)
                        return DataResult.error(() -> "Not enough distinct regular affixes for " + group + "/" + tier.id);
                    int available = tier.id.equals("fine") ? regular : regular + Math.min(1,special);
                    if (tier.minAffixes > available || tier.minSpecial > special)
                        return DataResult.error(() -> "Not enough distinct affixes for " + group + "/" + tier.id);
                }
            }
            return DataResult.success(t);
        });
    }

    static double midpointDamage(double low, double high) {
        return BigDecimal.valueOf(low).add(BigDecimal.valueOf(high)).divide(BigDecimal.TWO, 2, RoundingMode.HALF_UP).doubleValue();
    }

    static double round(double value) { return Math.round(value * 1_000_000) / 1_000_000d; }
    private GearRules() {}
}
