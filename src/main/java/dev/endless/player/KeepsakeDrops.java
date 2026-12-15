package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

final class KeepsakeDrops {
    record Chance(int success, int total) {
        static final Codec<Chance> CODEC = RecordCodecBuilder.<Chance>create(i -> i.group(
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("success").forGetter(Chance::success),
                ExtraCodecs.POSITIVE_INT.fieldOf("total").forGetter(Chance::total)
        ).apply(i, Chance::new)).validate(value -> value.success <= value.total
                ? DataResult.success(value) : DataResult.error(() -> "Chance exceeds total"));

        boolean roll(SplittableRandom random) {
            if (success == 0 || success == total) return success != 0;
            if (success == 1 && total == 2) return random.nextBoolean();
            return random.nextInt(total) < success;
        }
    }

    static final Codec<Item> ITEM = BuiltInRegistries.ITEM.byNameCodec().validate(item -> item != Items.AIR
            ? DataResult.success(item) : DataResult.error(() -> "A keepsake needs a non-air item"));
    record Table(Chance chestChance, Chance blueprintChance, Optional<Item> blueprintItem, Identifier id, String name, Item item) {
        static final Codec<Table> CODEC = RecordCodecBuilder.create(i -> i.group(
                Chance.CODEC.fieldOf("chest_chance").forGetter(Table::chestChance),
                Chance.CODEC.fieldOf("blueprint_chance").forGetter(Table::blueprintChance),
                ITEM.optionalFieldOf("blueprint_item").forGetter(Table::blueprintItem),
                Identifier.CODEC.fieldOf("keepsake_id").forGetter(Table::id),
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("name").forGetter(Table::name),
                ITEM.fieldOf("item").forGetter(Table::item)
        ).apply(i, Table::new));
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("endless", path); }
    private static final Identifier DEFAULT = id("default");
    private static final Chance COMMON = new Chance(1, 12);
    private static final Chance HALF = new Chance(1, 2);
    private static final Chance ALWAYS = new Chance(1, 1);
    // Research codecs also initialize on the loading thread, before the mod items are bound.
    private static final class Defaults {
        static final Table STANDARD = new Table(COMMON, HALF, Optional.empty(), id("wayfarer_crystal"), "旅人水晶", FeaturedItems.WAYFARER_CRYSTAL.get());
        static final Map<Identifier,Table> TABLES = Map.of(DEFAULT, STANDARD,
            id("treasure"), new Table(new Chance(1, 3), HALF, Optional.empty(), STANDARD.id, STANDARD.name, STANDARD.item),
            id("hidden"), new Table(ALWAYS, HALF, Optional.empty(), id("echo_seal"), "回声印玺", FeaturedItems.ECHO_SEAL.get()),
            id("lost_archive"), new Table(COMMON, ALWAYS, Optional.empty(), id("archive_fragment"), "档案馆残片", FeaturedItems.ARCHIVE_FRAGMENT.get()));
    }
    private static final DataCatalog<Table,Map<Identifier,Table>> TABLES =
            new DataCatalog<>("keepsake_drops", Table.CODEC, Map::copyOf);

    static void register(AddServerReloadListenersEvent event) { TABLES.register(event); }

    static List<Table> variants(ServerPlayer player) {
        var active = new java.util.TreeMap<>(Defaults.TABLES);
        var loaded = TABLES.get(player);
        if (loaded != null) active.putAll(loaded);
        return List.copyOf(active.values());
    }

    static Table forSource(ServerPlayer player, String source) {
        var tables = TABLES.get(player);
        var key = Identifier.tryParse(source.contains(":") ? source : "endless:" + source);
        return select(tables == null ? Map.of() : tables, key);
    }

    static Table select(Map<Identifier,Table> tables, Identifier source) {
        if (source != null) {
            if (tables.containsKey(source)) return tables.get(source);
            if (Defaults.TABLES.containsKey(source)) return Defaults.TABLES.get(source);
        }
        return tables.getOrDefault(DEFAULT, Defaults.STANDARD);
    }

    private KeepsakeDrops() {}
}
