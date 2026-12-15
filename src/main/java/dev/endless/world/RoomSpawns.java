package dev.endless.world;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.SplittableRandom;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.minecraft.world.entity.EntitySpawnReason;
import java.io.InputStreamReader;
import java.util.Objects;

@EventBusSubscriber(modid = "endless")
public final class RoomSpawns {
    private static final Map<ReloadableServerResources, Catalog> CATALOGS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final List<String> ROOM_TYPES = List.of("boss");
    private static final Set<String> PROFILES = Set.of("normal", "elite", "boss");
    private static final Codec<String> PROFILE = Codec.STRING.validate(name -> PROFILES.contains(name)
            ? DataResult.success(name) : DataResult.error(() -> "Unknown encounter profile: " + name));
    private static final int MAX_ENEMIES = 1024;
    private static final Codec<Integer> COUNT = Codec.DOUBLE.comapFlatMap(number ->
            number >= 0 && number <= MAX_ENEMIES && number == Math.rint(number)
                    ? DataResult.success(number.intValue())
                    : DataResult.error(() -> "Expected an integer between 0 and " + MAX_ENEMIES), Integer::doubleValue);

    public record Spawn(Identifier entity, String profile) {
        public static final Codec<Spawn> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("entity").forGetter(Spawn::entity),
                PROFILE.optionalFieldOf("profile", "normal").forGetter(Spawn::profile)
        ).apply(i, Spawn::new));
    }

    private record Entry(Identifier entity, int count, int perExtraPlayer, String profile,
                         List<Identifier> alternatives, int minStage, int minDifficulty, List<String> themes,
                         double perStage, double perDifficulty) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("entity").forGetter(Entry::entity),
                COUNT.fieldOf("count").forGetter(Entry::count),
                COUNT.optionalFieldOf("per_extra_player", 0).forGetter(Entry::perExtraPlayer),
                PROFILE.optionalFieldOf("profile", "normal").forGetter(Entry::profile),
                Identifier.CODEC.listOf().optionalFieldOf("alternatives",List.of()).forGetter(Entry::alternatives),
                Codec.intRange(0,1000).optionalFieldOf("min_stage",0).forGetter(Entry::minStage),
                Codec.intRange(0,21).optionalFieldOf("min_difficulty",0).forGetter(Entry::minDifficulty),
                Codec.STRING.listOf().optionalFieldOf("themes",List.of()).forGetter(Entry::themes),
                Codec.doubleRange(0,16).optionalFieldOf("per_stage",0.0).forGetter(Entry::perStage),
                Codec.doubleRange(0,16).optionalFieldOf("per_difficulty",0.0).forGetter(Entry::perDifficulty)
        ).apply(i, Entry::new));

        int countFor(int partySize) { return count + (partySize - 1) * perExtraPlayer; }
    }

    private static final Codec<List<Entry>> ENTRIES = Entry.CODEC.listOf().fieldOf("entries").codec().validate(entries ->
            entries.stream().mapToLong(e -> e.countFor(4)).sum() <= MAX_ENEMIES ? DataResult.success(entries)
                    : DataResult.error(() -> "A room can contain at most " + MAX_ENEMIES + " enemies"));

    private record Layer(String pack, List<Entry> entries) {}

    private static final class Catalog extends SimplePreparableReloadListener<Map<String, List<Layer>>> {
        private Map<String, List<Layer>> layers = Map.of();
        private final Map<String, List<Entry>> resolved = new HashMap<>();
        private final Map<Identifier, Boolean> mobTypes = new HashMap<>();

        @Override protected Map<String, List<Layer>> prepare(ResourceManager manager, ProfilerFiller profiler) {
            var rooms = new HashMap<String, List<Layer>>();
            for (String room : ROOM_TYPES) {
                var path = Identifier.fromNamespaceAndPath("endless", "endless/room_spawns/" + room + ".json");
                var candidates = new ArrayList<Layer>();
                for (var resource : manager.getResourceStack(path).reversed()) {
                    try (var reader = resource.openAsReader()) {
                        candidates.add(readLayer(resource.sourcePackId(), reader));
                    } catch (IOException | RuntimeException error) {
                        LogUtils.getLogger().error("Invalid room spawn file {} in pack {}: {}", path, resource.sourcePackId(), error.getMessage());
                    }
                }
                // A pack filter can remove even the mod's normal resource-stack entry.
                // Keep the shipped JSON as the final fallback; valid higher-priority empty lists still win.
                String file = "data/" + path.getNamespace() + "/" + path.getPath();
                try (var input = Objects.requireNonNull(RoomSpawns.class.getResourceAsStream("/" + file), file);
                     var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                    candidates.add(readLayer("endless (bundled)", reader));
                } catch (IOException | RuntimeException error) {
                    throw new IllegalStateException("Unreadable bundled room spawn file " + file, error);
                }
                rooms.put(room, List.copyOf(candidates));
            }
            return Map.copyOf(rooms);
        }

        private static Layer readLayer(String pack, Reader reader) {
            return new Layer(pack, ENTRIES.parse(JsonOps.INSTANCE, GsonHelper.parse(reader)).getOrThrow());
        }

        @Override protected void apply(Map<String, List<Layer>> rooms, ResourceManager manager, ProfilerFiller profiler) {
            layers = rooms;
            resolved.clear();
            mobTypes.clear();
        }

        List<Entry> entries(ServerLevel level, String room) {
            return resolved.computeIfAbsent(room, key -> {
                for (var layer : layers.getOrDefault(key, List.of())) {
                    var invalid = layer.entries.stream().flatMap(e -> java.util.stream.Stream.concat(java.util.stream.Stream.of(e.entity), e.alternatives.stream()))
                            .filter(id -> !mobTypes.computeIfAbsent(id, entity -> isMob(level, entity))).findFirst();
                    if (invalid.isEmpty()) return layer.entries;
                    LogUtils.getLogger().error("Invalid room spawn file {} in pack {}: {} is not an enabled mob", key, layer.pack, invalid.get());
                }
                throw new dev.endless.ui.UiText.Failure("spawn_config",key);
            });
        }

        // EntityType erases the factory's Mob subclass. Probe once per type on the server thread, without adding it to the level.
        private static boolean isMob(ServerLevel level, Identifier id) {
            var type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
            if (type == null || !type.isEnabled(level.enabledFeatures()) || !type.canSerialize()) return false;
            try {
                // Peaceful blocks actual hostile spawns, but must not invalidate the data pack until reload.
                return type.create(level, new net.minecraft.world.entity.EntitySpawnRequest(EntitySpawnReason.EVENT,true)) instanceof Mob;
            } catch (RuntimeException ex) {
                LogUtils.getLogger().error("Failed to create encounter entity {}", id, ex);
                return false;
            }
        }
    }

    @SubscribeEvent
    public static void register(AddServerReloadListenersEvent event) {
        var catalog = new Catalog();
        CATALOGS.put(event.getServerResources(), catalog);
        event.addListener(Identifier.parse("endless:room_spawns"), catalog);
    }

    public static List<Spawn> configuredEnemies(MinecraftServer server) {
        var catalog = CATALOGS.get(server.getServerResources().managers());
        var level = server.getLevel(Arena.DIMENSION);
        if (catalog == null || level == null) return List.of();
        var enemies = new java.util.LinkedHashSet<Spawn>();
        for (var species : ForestMap.Species.values()) enemies.add(new Spawn(Identifier.parse(species.entity),"normal"));
        for (String room : ROOM_TYPES) for (Entry entry : catalog.entries(level, room)) {
            if (entry.countFor(4) == 0 && entry.perStage == 0 && entry.perDifficulty == 0) continue;
            enemies.add(new Spawn(entry.entity, entry.profile));
            entry.alternatives.forEach(id -> enemies.add(new Spawn(id, entry.profile)));
        }
        return List.copyOf(enemies);
    }

    static List<Spawn> plan(MinecraftServer server, String type, int partySize, int stage, int difficulty,
                            String theme, long seed, boolean elites) {
        if (!ROOM_TYPES.contains(type)) return List.of();
        var catalog = CATALOGS.get(server.getServerResources().managers());
        if (catalog == null) throw new IllegalStateException("地图刷怪配置尚未加载");
        var plan = new ArrayList<Spawn>();
        var random = new SplittableRandom(seed);
        for (Entry entry : catalog.entries(server.getLevel(Arena.DIMENSION), type)) {
            if (stage < entry.minStage || difficulty < entry.minDifficulty || (!entry.themes.isEmpty() && !entry.themes.contains(theme))) continue;
            int count = (int)Math.min(MAX_ENEMIES-plan.size(), entry.countFor(Math.clamp(partySize, 1, 4))
                    + entry.perStage * Math.max(0,stage-1) + entry.perDifficulty * difficulty);
            for (int i=0;i<count;i++) {
                int variant = stage == 0 ? 0 : random.nextInt(1+entry.alternatives.size());
                String profile = entry.profile;
                if (profile.equals("normal") && ((elites && (i == 0 || random.nextInt(3) == 0))
                        || (difficulty >= 3 && random.nextInt(30) < difficulty / 2))) profile = "elite";
                plan.add(new Spawn(variant == 0 ? entry.entity : entry.alternatives.get(variant-1),profile));
            }
        }
        return List.copyOf(plan);
    }

    private RoomSpawns() {}
}
