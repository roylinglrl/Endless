package dev.endless.player;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
final class GemRules {
    private static final Set<String> WEAPON = Set.of("attack_damage");
    private static final Set<String> DEFENSE = Set.of("attack_damage");

    record Effect(String stat, double amount) {
        Component text() {
            return Component.translatable("endless.gear.affix." + stat, BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString());
        }
    }

    record Scale(String stat, List<Double> amounts) {
        static final Codec<Scale> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("stat").forGetter(Scale::stat),
                Codec.doubleRange(0.000001, 10000).listOf(10, 10).fieldOf("amount_by_tier").forGetter(Scale::amounts)
        ).apply(i, Scale::new));

        Effect at(int tier) { return new Effect(stat, amounts.get(tier - 1)); }
    }

    record Definition(int weight, Scale weapon, Scale defense, Optional<List<Component>> names) {
        static final Codec<Definition> CODEC = RecordCodecBuilder.<Definition>create(i -> i.group(
                Codec.intRange(0, 1000000).fieldOf("drop_weight").forGetter(Definition::weight),
                Scale.CODEC.fieldOf("weapon").forGetter(Definition::weapon),
                Scale.CODEC.fieldOf("armor").forGetter(Definition::defense),
                ComponentSerialization.CODEC.listOf(10, 10).optionalFieldOf("name_by_tier").forGetter(Definition::names)
        ).apply(i, Definition::new)).validate(d -> WEAPON.contains(d.weapon.stat) && DEFENSE.contains(d.defense.stat)
                ? DataResult.success(d) : DataResult.error(() -> "Unsupported weapon or armor gem effect"));

        Component name(int tier, Component base) {
            if (tier < 1 || tier > 10) return base;
            return names.isPresent() ? names.get().get(tier - 1)
                    : Component.translatable("endless.gem.name.tier_" + tier, base);
        }
    }

    private record Weights(int none, int one, int two) {
        static final Codec<Weights> CODEC = RecordCodecBuilder.<Weights>create(i -> i.group(
                Codec.intRange(0, 1000000).fieldOf("zero").forGetter(Weights::none),
                Codec.intRange(0, 1000000).fieldOf("one").forGetter(Weights::one),
                Codec.intRange(0, 1000000).fieldOf("two").forGetter(Weights::two)
        ).apply(i, Weights::new)).validate(w -> w.none + w.one + w.two > 0
                ? DataResult.success(w) : DataResult.error(() -> "At least one socket count must have positive weight"));
    }

    private static final Identifier DEFAULT = Identifier.fromNamespaceAndPath("endless", "default");
    private static final DataCatalog<Weights, Map<Identifier, Weights>> SOCKETS =
            new DataCatalog<>("gem_sockets", Weights.CODEC, data -> data);
    private static final DataCatalog<Definition, Map<Identifier, Definition>> GEMS =
            new DataCatalog<>("gems", Definition.CODEC, data -> data);

    private GemRules() {}

    static boolean allowed(String group, String stat) {
        return (group.equals("weapon") ? WEAPON : DEFENSE).contains(stat);
    }

    @SubscribeEvent public static void reload(AddServerReloadListenersEvent event) {
        SOCKETS.register(event);
        GEMS.register(event);
    }

    static int rollCount(net.minecraft.server.MinecraftServer server, RandomGenerator random) {
        var w = SOCKETS.get(server).get(DEFAULT);
        if (w == null) return 0;
        int pick = random.nextInt(w.none + w.one + w.two);
        return pick < w.none ? 0 : pick < w.none + w.one ? 1 : 2;
    }

    static Definition definition(ServerPlayer player, ItemStack stack) {
        return GEMS.get(player).get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    static ItemStack randomGem(ServerPlayer player, SplittableRandom random, int tier) {
        var definitions = GEMS.get(player);
        var available = definitions.entrySet().stream().filter(e -> e.getValue().weight > 0 &&
                BuiltInRegistries.ITEM.getOptional(e.getKey()).filter(item -> item != Items.AIR).isPresent()).toList();
        long sum = available.stream().mapToLong(e -> e.getValue().weight).sum();
        if (sum == 0) return ItemStack.EMPTY;
        long pick = random.nextLong(sum);
        for (var entry : available) {
            pick -= entry.getValue().weight;
            if (pick < 0) return GemSockets.withTier(BuiltInRegistries.ITEM.getOptional(entry.getKey()).orElseThrow().getDefaultInstance(),
                    tier, entry.getValue());
        }
        throw new IllegalStateException("Empty gem roll");
    }

    // Creative search and vanilla /give can build a loose item before a server or datapack is available.
    private static final class Bundled {
        static final Map<Identifier, Definition> GEMS = load();

        private static Map<Identifier, Definition> load() {
            var entries = new HashMap<Identifier, Definition>();
            for (var gem : FeaturedItems.GEMS) {
                var id = gem.getId();
                var path = "/data/" + id.getNamespace() + "/endless/gems/" + id.getPath() + ".json";
                try (var stream = GemRules.class.getResourceAsStream(path)) {
                    if (stream == null) throw new IllegalStateException("Missing gem definition " + path);
                    var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                    entries.put(id, Definition.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
                } catch (IOException ex) { throw new java.io.UncheckedIOException(ex); }
            }
            return Map.copyOf(entries);
        }
    }

    static Definition bundled(ItemStack stack) {
        return Bundled.GEMS.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }
}
