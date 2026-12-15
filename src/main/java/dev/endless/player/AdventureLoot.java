package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.ui.UiText;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.function.ToIntFunction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class AdventureLoot {
    private static final Codec<Integer> WEIGHT = ExtraCodecs.POSITIVE_INT;
    private static final Codec<String> NAME = Codec.STRING.validate(value -> value.isBlank()
            ? DataResult.error(() -> "Expected a display name") : DataResult.success(value));

    private record Prize(ItemStack stack, int weight, int minDepth, int maxDepth, Optional<EquipmentSlot> slot, boolean unique,int minParty,int maxParty) {
        static final Codec<Prize> CODEC = RecordCodecBuilder.<Prize>create(i -> i.group(
                ItemStack.CODEC.validate(ItemStack::validateStrict).fieldOf("stack").forGetter(Prize::stack),
                WEIGHT.optionalFieldOf("weight", 1).forGetter(Prize::weight),
                ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("min_depth", 0).forGetter(Prize::minDepth),
                ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("max_depth", Integer.MAX_VALUE).forGetter(Prize::maxDepth),
                EquipmentSlot.CODEC.optionalFieldOf("slot").forGetter(Prize::slot),
                Codec.BOOL.optionalFieldOf("unique", false).forGetter(Prize::unique),
                Codec.intRange(1,4).optionalFieldOf("min_party",1).forGetter(Prize::minParty),
                Codec.intRange(1,4).optionalFieldOf("max_party",4).forGetter(Prize::maxParty)
        ).apply(i, Prize::new)).validate(p -> p.maxDepth < p.minDepth
                ? DataResult.error(() -> "max_depth is below min_depth") : DataResult.success(p));
    }

    private record Quality(String name, TextColor color, int affixes, int weight, Map<String, Integer> roomWeights) {
        static final Codec<Quality> CODEC = RecordCodecBuilder.create(i -> i.group(
                NAME.fieldOf("name").forGetter(Quality::name),
                TextColor.CODEC.fieldOf("color").forGetter(Quality::color),
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("affixes").forGetter(Quality::affixes),
                WEIGHT.optionalFieldOf("weight", 1).forGetter(Quality::weight),
                Codec.unboundedMap(Codec.STRING, WEIGHT).optionalFieldOf("room_weights", Map.of()).forGetter(Quality::roomWeights)
        ).apply(i, Quality::new));
        int weightFor(String room) { return roomWeights.getOrDefault(room, weight); }
    }

    private record Affix(Identifier id, String name, Holder<Attribute> attribute, double amount,
                         AttributeModifier.Operation operation, List<EquipmentSlot> slots, int weight) {
        static final Codec<Affix> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("id").forGetter(Affix::id),
                NAME.fieldOf("name").forGetter(Affix::name),
                Attribute.CODEC.fieldOf("attribute").forGetter(Affix::attribute),
                Codec.DOUBLE.fieldOf("amount").forGetter(Affix::amount),
                AttributeModifier.Operation.CODEC.optionalFieldOf("operation", AttributeModifier.Operation.ADD_VALUE).forGetter(Affix::operation),
                EquipmentSlot.CODEC.listOf().fieldOf("slots").forGetter(Affix::slots),
                WEIGHT.optionalFieldOf("weight", 1).forGetter(Affix::weight)
        ).apply(i, Affix::new));

        RolledGear.CodexAffix codexPage(ServerPlayer player) {
            if (amount > 0 && operation == AttributeModifier.Operation.ADD_VALUE) {
                var standard = RolledGear.standardAttributeAffix(player, name, attribute);
                if (standard.isPresent()) return standard.get();
            }
            String stat = attribute.value().getDescriptionId();
            String key = "reward/" + stat + "/" + operation.getSerializedName() + "/" + (amount > 0 ? "up/" : "down/") + name;
            Component detail = Component.translatable(amount > 0 ? "endless.codex.attribute.increase"
                    : "endless.codex.attribute.decrease", Component.translatable(stat));
            return new RolledGear.CodexAffix(key, "regular", name, detail, Identifier.withDefaultNamespace("enchanted_book"));
        }

        boolean matches(ItemAttributeModifiers.Entry entry) {
            var applied = entry.modifier();
            if (!attribute.equals(entry.attribute()) || applied.operation() != operation || Math.signum(applied.amount()) != Math.signum(amount))
                return false;
            return slots.stream().anyMatch(slot -> entry.slot().test(slot)
                    && applied.is(id.withPrefix("reward_affix/").withSuffix("/" + slot.getName())));
        }
    }

    private record Pool(List<String> rooms, List<Prize> items, List<Quality> qualities, List<Affix> affixes) {
        static final Codec<Pool> CODEC = RecordCodecBuilder.<Pool>create(i -> i.group(
                Codec.STRING.listOf().optionalFieldOf("rooms", List.of()).forGetter(Pool::rooms),
                Prize.CODEC.listOf().fieldOf("items").forGetter(Pool::items),
                Quality.CODEC.listOf().optionalFieldOf("qualities", List.of()).forGetter(Pool::qualities),
                Affix.CODEC.listOf().optionalFieldOf("affixes", List.of()).forGetter(Pool::affixes)
        ).apply(i, Pool::new)).validate(pool -> {
            var ids = new HashSet<Identifier>();
            for (Affix affix : pool.affixes) {
                if (!ids.add(affix.id)) return DataResult.error(() -> "Duplicate affix " + affix.id);
                if (affix.slots.isEmpty() || !Double.isFinite(affix.amount) || affix.amount == 0) {
                    return DataResult.error(() -> "Invalid effect for affix " + affix.id);
                }
            }
            for (Prize prize : pool.items) {
                if (prize.slot.isEmpty() || pool.qualities.isEmpty()) continue;
                int available = pool.affixesFor(prize.slot.get()).size();
                if (pool.qualities.stream().noneMatch(q -> q.affixes <= available)) {
                    return DataResult.error(() -> "No applicable quality for " + prize.stack.getItem() + " in " + prize.slot.get());
                }
            }
            return DataResult.success(pool);
        });

        List<Affix> affixesFor(EquipmentSlot slot) {
            return affixes.stream().filter(affix -> affix.slots.contains(slot)).toList();
        }
    }

    private static final DataCatalog<Pool, List<Pool>> CATALOG =
            new DataCatalog<>("reward_pools", Pool.CODEC, entries -> List.copyOf(entries.values()));

    private record Candidate(Pool pool, Prize prize) {
        boolean weapon() {
            return prize.slot.orElse(null)==EquipmentSlot.MAINHAND || !ArsenalItems.family(prize.stack).isEmpty();
        }
    }
    private AdventureLoot() {}
    static List<ItemStack> creativeVariants(ServerPlayer player) {
        var items = ItemStackLinkedSet.createTypeAndComponentsSet();
        for (var pool : CATALOG.get(player)) for (var prize : pool.items()) {
            var template = prize.stack();
            if (prize.unique()) items.add(template.copyWithCount(1));
            else if (template.has(DataComponents.CUSTOM_NAME) || template.hasNonDefault(DataComponents.ITEM_NAME))
                items.add(template.copyWithCount(1));
        }
        return List.copyOf(items);
    }
    public static List<ItemStack> codexItems(ServerPlayer player) {
        return CATALOG.get(player).stream().flatMap(pool -> pool.items.stream())
                .map(prize -> prize.stack.copy()).toList();
    }

    @SubscribeEvent
    public static void register(AddServerReloadListenersEvent event) {
        CATALOG.register(event);
    }

    private static List<Affix> legacyDefinitions(ServerPlayer player) {
        return CATALOG.get(player).stream().filter(pool -> pool.qualities.stream().anyMatch(q -> q.affixes > 0))
                .flatMap(pool -> pool.affixes.stream()).distinct().toList();
    }

    static boolean legacyQualityName(ServerPlayer player, ItemStack stack, String name, TextColor color, Component base) {
        // These seven ordinary items and their white zero-affix quality predate the gear_roll marker.
        if (name.equals("普通") && color.getValue() == 0xffffff && (stack.is(Items.IRON_SWORD) || stack.is(Items.DIAMOND_SWORD)
                || stack.is(Items.IRON_AXE) || stack.is(Items.IRON_BOOTS) || stack.is(Items.IRON_CHESTPLATE)
                || stack.is(Items.CHAINMAIL_CHESTPLATE) || stack.is(Items.SHIELD))
                && base.equals(stack.getItemName())) return true;
        return CATALOG.get(player).stream().anyMatch(pool ->
                pool.qualities.stream().anyMatch(q -> q.name.equals(name) && q.color.equals(color))
                && pool.items.stream().anyMatch(p -> p.slot.isPresent() && p.stack.is(stack.getItem())));
    }

    /** The oldest reward pools appended one row of affix names; vanilla already lists their applied modifiers. */
    static ItemStack normalizeLegacyLore(ServerPlayer player, ItemStack stack) {
        var lore = stack.get(DataComponents.LORE);
        if (lore == null || lore.lines().isEmpty()) return stack;
        var modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers().stream()
                .filter(e -> e.modifier().id().getPath().startsWith("reward_affix/")).toList();
        if (modifiers.isEmpty()) return stack;
        var last = lore.lines().getLast();
        var style = last.getStyle();
        if (style.getColor() == null || !style.equals(Style.EMPTY.withColor(style.getColor()).withItalic(false))) return stack;
        var definitions = legacyDefinitions(player);
        var names = new ArrayList<String>();
        for (var modifier : modifiers) {
            var matching = definitions.stream().filter(a -> a.matches(modifier)).map(Affix::name).distinct().toList();
            if (matching.size() > 1) return stack;
            var name = matching.isEmpty() ? historicalAffixName(modifier) : matching.getFirst();
            if (name == null) return stack;
            names.add(name);
        }
        var structured = UiText.join(" · ", names.stream().map(UiText::literal).toList()).setStyle(style);
        var literal = Component.literal(String.join(" · ", names)).setStyle(style);
        if (!last.equals(structured) && !last.equals(literal)) return stack;
        // A pack can author that very same line. Stop when we have reached its original lore.
        boolean authored = CATALOG.get(player).stream().flatMap(pool -> pool.items.stream())
                .anyMatch(prize -> prize.stack.is(stack.getItem()) && lore.equals(prize.stack.get(DataComponents.LORE)));
        if (authored) return stack;
        var result = stack.copy();
        result.set(DataComponents.LORE, new ItemLore(lore.lines().subList(0, lore.lines().size() - 1)));
        return result;
    }

    private static String historicalAffixName(ItemAttributeModifiers.Entry entry) {
        var id = entry.modifier().id();
        if (!id.getNamespace().equals("endless")) return null;
        var parts = id.getPath().split("/");
        if (parts.length != 3 || !parts[2].equals(entry.slot().getSerializedName())) return null;
        return switch (parts[1]) {
            case "sharp" -> "锋利";
            case "swift" -> "轻捷";
            case "reach" -> "长锋";
            case "ward" -> "坚甲";
            case "hearty" -> "生机";
            case "anchored" -> "稳固";
            default -> null;
        };
    }

    static ItemStack normalizeLegacyName(ServerPlayer player, ItemStack stack) {
        if (RolledGear.isRolled(stack) || GearNames.hasPrefixes(stack)) return stack;
        var modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers();
        if (modifiers.stream().noneMatch(entry -> entry.modifier().id().getPath().startsWith("reward_affix/"))) return stack;
        var definitions = legacyDefinitions(player);
        var names = new LinkedHashSet<Component>();
        for (var entry : modifiers) {
            if (!entry.modifier().id().getPath().startsWith("reward_affix/")) continue;
            var matches = matchingRewardAffixes(definitions, entry).stream().map(Affix::name).distinct().toList();
            String name = matches.isEmpty() ? historicalAffixName(entry) : matches.size() == 1 ? matches.getFirst() : null;
            if (name != null) names.add(UiText.literal(name));
        }
        if (names.isEmpty()) return stack;
        var result = stack.copy();
        GearNames.set(result, List.copyOf(names));
        return result;
    }

    private static List<Affix> matchingRewardAffixes(List<Affix> definitions, ItemAttributeModifiers.Entry modifier) {
        var matches = definitions.stream().filter(affix -> affix.matches(modifier)).toList();
        if (matches.size() < 2) return matches;
        var exact = matches.stream().filter(affix -> affix.amount == modifier.modifier().amount()).toList();
        return exact.isEmpty() ? matches : exact;
    }

    public static List<RolledGear.CodexAffix> legacyCodexAffixes(ServerPlayer player) {
        var pages = new LinkedHashMap<String, RolledGear.CodexAffix>();
        for (var affix : legacyDefinitions(player)) {
            var page = affix.codexPage(player);
            pages.putIfAbsent(page.key(), page);
        }
        return List.copyOf(pages.values());
    }

    public static List<String> legacyDiscoveredAffixes(ServerPlayer player, ItemStack stack) {
        var modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers().stream()
                .filter(entry -> entry.modifier().id().getPath().startsWith("reward_affix/")).toList();
        if (modifiers.isEmpty()) return List.of();
        var definitions = legacyDefinitions(player);
        var found = new LinkedHashSet<String>();
        for (var modifier : modifiers) {
            var candidates = matchingRewardAffixes(definitions, modifier);
            var keys = candidates.stream().map(affix -> affix.codexPage(player).key()).distinct().toList();
            if (keys.size() == 1) found.add(keys.getFirst());
        }
        return List.copyOf(found);
    }

    public static boolean hasRoomPool(MinecraftServer server, String room) {
        return CATALOG.get(server).stream().anyMatch(pool -> pool.rooms.contains(room) && !pool.items.isEmpty());
    }

    /** The caller saves the actual stacks before opening the personal chest. */
    public static List<ItemStack> roll(ServerPlayer player, long seed, int depth, String roomType) {
        var run=RunRelics.run(player);
        var random = ExpeditionKit.roomRandom(player, seed, (run==null ? 0 : run.teamIndex(player.getUUID())*0x5bf03635ac48a135L)
                ^ (0x9e3779b97f4a7c15L * (depth + 1L)) ^ roomType.hashCode());
        return roll(player, depth, roomType, random, ExpeditionKit.gearRandom(player, 0x6de37ff2ed32a110L + depth), 0);
    }

    static List<ItemStack> roll(ServerPlayer player, int depth, String roomType, SplittableRandom random, SplittableRandom gear, int tier) {
        var candidates = new ArrayList<Candidate>();
        var run=RunRelics.run(player);
        int party=run==null ? 1 : run.initialPartySize();
        for (var pool : CATALOG.get(player)) {
            if (!pool.rooms.isEmpty() && !pool.rooms.contains(roomType)) continue;
            for (var prize : pool.items) {
                if (depth >= prize.minDepth && depth <= prize.maxDepth && party>=prize.minParty && party<=prize.maxParty
                        && ArsenalItems.eligible(player,prize.stack)) candidates.add(new Candidate(pool, prize));
            }
        }
        var result = new ArrayList<ItemStack>();
        int rolls = random.nextInt(1, 4);
        // Gate the whole weapon pool once per chest. Adding weapon variants must not bypass this limit.
        int weaponChance = switch (roomType) {
            case "boss" -> 60;
            case "elite", "treasure", "hidden" -> 35;
            default -> 20;
        };
        if (random.nextInt(100) >= weaponChance) candidates.removeIf(Candidate::weapon);
        while (!candidates.isEmpty() && result.size() < rolls) {
            Candidate chosen = weighted(candidates, c -> c.prize.weight, random);
            if (chosen.prize.unique) {
                result.add(RolledGear.roll(player, chosen.prize.stack, gear, roomType, "unique", tier));
            } else if (chosen.pool.qualities.isEmpty()) {
                result.add(RolledGear.roll(player, chosen.prize.stack, gear, roomType, "", tier));
            } else {
                // Preserve the explicit fixed-affix tables in older third-party reward packs.
                result.add(decorate(chosen, random, roomType));
            }
            var awarded=result.getLast();
            if (run!=null && run.rule("scarcity") && awarded.getCount()>1 && ArsenalItems.consumable(awarded)) awarded.setCount(Math.max(1,awarded.getCount()/2));
            if (chosen.weapon()) {
                candidates.removeIf(Candidate::weapon);
            } else if (!RolledGear.isRolled(awarded)) {
                candidates.removeIf(c -> c.prize.stack.getItem() == chosen.prize.stack.getItem());
            }
        }
        return List.copyOf(result);
    }

    private static <T> T weighted(List<T> entries, ToIntFunction<T> weight, SplittableRandom random) {
        long ticket = random.nextLong(entries.stream().mapToLong(weight::applyAsInt).sum());
        for (T entry : entries) {
            ticket -= weight.applyAsInt(entry);
            if (ticket < 0) return entry;
        }
        throw new IllegalStateException("Empty weighted reward pool");
    }

    private static ItemStack decorate(Candidate chosen, SplittableRandom random, String roomType) {
        ItemStack stack = chosen.prize.stack.copy();
        if (chosen.prize.slot.isEmpty()) return stack;
        EquipmentSlot slot = chosen.prize.slot.get();
        var eligible = new ArrayList<>(chosen.pool.affixesFor(slot));
        var qualities = chosen.pool.qualities.stream().filter(q -> q.affixes <= eligible.size()).toList();
        Quality quality = weighted(qualities, q -> q.weightFor(roomType), random);
        RolledGear.colorItemName(stack, quality.color);
        if (quality.affixes == 0) return stack;
        var modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        if (modifiers.modifiers().isEmpty()) modifiers = stack.getItem().getDefaultAttributeModifiers(stack);
        var prefixes = new LinkedHashSet<Component>();
        for (int i = 0; i < quality.affixes; i++) {
            Affix affix = weighted(eligible, Affix::weight, random);
            eligible.remove(affix);
            prefixes.add(UiText.literal(affix.name()));
            var id = affix.id.withPrefix("reward_affix/").withSuffix("/" + slot.getName());
            modifiers = modifiers.withModifierAdded(affix.attribute, new AttributeModifier(id, affix.amount, affix.operation),
                    EquipmentSlotGroup.bySlot(slot));
        }
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, modifiers);
        GearNames.set(stack, List.copyOf(prefixes));
        return stack;
    }
}
