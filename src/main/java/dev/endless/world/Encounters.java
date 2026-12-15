package dev.endless.world;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

final class Encounters extends SavedData {
    private static final int FIRST_LANE_X = 8;
    private static final int LEGACY_FIRST_LANE_X = -28_999_992;
    private static final int LANE_SPACING = 96;
    private static final int ROOM_SPACING = 48;
    private static final String NEAR_ORIGIN = "trail_near_origin";

    enum State implements StringRepresentable {
        PENDING, ALIVE, RESOLVED, SKIPPED;

        @Override public String getSerializedName() { return name().toLowerCase(java.util.Locale.ROOT); }
        boolean spawned() { return this == ALIVE || this == RESOLVED; }
    }

    record Entry(RoomSpawns.Spawn spawn, State state) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                RoomSpawns.Spawn.CODEC.fieldOf("spawn").forGetter(Entry::spawn),
                StringRepresentable.fromEnum(State::values).fieldOf("state").forGetter(Entry::state)
        ).apply(i, Entry::new));
    }

    /** Only mutated on the server thread. Counts are derived again from the entries on load. */
    static final class Roster {
        private final List<Entry> entries;
        private final LinkedHashSet<RoomSpawns.Spawn> seen = new LinkedHashSet<>();
        private List<RoomSpawns.Spawn> spawnedTypes;
        private int pending, total, remaining;

        Roster(List<Entry> entries) {
            this.entries = new ArrayList<>(entries);
            for (var entry : entries) {
                if (entry.state() == State.PENDING) pending++;
                if (entry.state() == State.ALIVE) remaining++;
                if (entry.state().spawned()) {
                    total++;
                    seen.add(entry.spawn());
                }
            }
            spawnedTypes = List.copyOf(seen);
        }

        void update(int index, State next) {
            var entry = entries.get(index);
            State old = entry.state();
            if (old == next || old == State.RESOLVED || old == State.SKIPPED) return;
            if (old == State.PENDING) {
                pending--;
                if (next.spawned()) {
                    total++;
                    if (seen.add(entry.spawn())) spawnedTypes = List.copyOf(seen);
                }
            }
            if (old == State.ALIVE) remaining--;
            if (next == State.ALIVE) remaining++;
            entries.set(index, new Entry(entry.spawn(), next));
        }

        void add(List<RoomSpawns.Spawn> wave) {
            for (var spawn : wave) entries.add(new Entry(spawn, State.PENDING));
            pending += wave.size();
        }
    }

    record Room(int slot, int depth, String type, long seed, int partySize, UUID generation, Roster roster, CompoundTag data) {
        private static final MapCodec<Either<List<Entry>, Integer>> ENTRIES = Codec.mapEither(
                Entry.CODEC.listOf().fieldOf("entries"), Codec.INT.fieldOf("defeated"));
        static final Codec<Room> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.intRange(0, Integer.MAX_VALUE).fieldOf("slot").forGetter(Room::slot),
                Codec.intRange(0, Integer.MAX_VALUE).fieldOf("depth").forGetter(Room::depth),
                Codec.STRING.fieldOf("type").forGetter(Room::type),
                Codec.LONG.fieldOf("seed").forGetter(Room::seed),
                Codec.intRange(1, 4).fieldOf("party_size").forGetter(Room::partySize),
                UUIDUtil.CODEC.fieldOf("generation").forGetter(Room::generation),
                ENTRIES.forGetter(room -> Either.left(room.roster.entries)),
                CompoundTag.CODEC.optionalFieldOf("objective", new CompoundTag()).forGetter(Room::data)
        ).apply(i, (slot, depth, type, seed, party, generation, saved, state) -> new Room(slot, depth, type, seed, party,
                generation, new Roster(saved.map(entries -> entries, mask -> legacy(type, party, mask))), state.copy())));

        static Room create(int slot, int depth, String type, long seed, int party, List<RoomSpawns.Spawn> plan) {
            return new Room(slot, depth, type, seed, party, UUID.randomUUID(),
                    new Roster(plan.stream().map(spawn -> new Entry(spawn, State.PENDING)).toList()), new CompoundTag());
        }

        // The previous save format encoded only deaths. Its surviving UUIDs must be reconciled with the world.
        private static List<Entry> legacy(String type, int party, int defeated) {
            if (type.equals("rest")) return List.of();
            boolean boss = type.equals("boss");
            int count = boss || type.equals("elite") ? party : party + 1;
            var entries = new ArrayList<Entry>();
            for (int i = 0; i < count; i++) {
                String profile = i == 0 && (boss || type.equals("elite")) ? type : "normal";
                var id = Identifier.withDefaultNamespace(boss && i == 0 ? "vindicator" : "husk");
                entries.add(new Entry(new RoomSpawns.Spawn(id, profile), (defeated & (1 << i)) == 0 ? State.PENDING : State.RESOLVED));
            }
            return entries;
        }

        int size() { return roster.entries.size(); }
        Entry entry(int index) { return roster.entries.get(index); }
        List<RoomSpawns.Spawn> spawnedTypes() { return roster.spawnedTypes; }
        int enemies() { return roster.total; }
        int remaining() { return roster.remaining; }
        boolean hasPending() { return roster.pending > 0; }
        boolean defeated() { return !hasPending() && roster.remaining == 0; }
        String outcome() {
            if (data.contains("outcome")) return data.getStringOr("outcome", "");
            return defeated() ? "success" : "pending";
        }
        boolean cleared() { return !outcome().equals("pending"); }
        boolean woodlandRoute() { return data.contains("grove_x"); }
        int groveStep() { return data.getIntOr("grove_step",WoodlandRoute.LEGACY_STEP); }
        int radius() { return woodlandRoute() && ForestTrail.forest(this) ? groveStep()/2-1 : switch (data.getIntOr("arena_chunks", 0)) { case 5 -> 39; case 7 -> 55; default -> 23; }; }
        int spatialRadius() {
            if (ForestLab.is(this)) return ForestMap.SIZE/32;
            return woodlandRoute() ? (groveStep()/16)/2 : chunkRadius();
        }
        int chunkRadius() { return radius() >> 4; }
        BlockPos center() {
            if (woodlandRoute()) return new BlockPos(data.getIntOr("grove_x",8),RoomBlocks.Y,data.getIntOr("grove_z",8));
            if (data.contains("trail_lane")) {
                int lane = data.getIntOr("trail_lane", 0);
                if (data.getBooleanOr(NEAR_ORIGIN, false))
                    return new BlockPos(FIRST_LANE_X - LANE_SPACING * lane, RoomBlocks.Y, 8 + ROOM_SPACING * depth);
                return new BlockPos(LEGACY_FIRST_LANE_X + LANE_SPACING * lane, RoomBlocks.Y, 1_000_008 + ROOM_SPACING * depth);
            }
            if (!data.contains("cell")) return RoomBlocks.center(slot, depth);
            int cell = data.getIntOr("cell", 0);
            if (ForestLab.campaign(this)) return new BlockPos(8 + (cell % 8192) * 1024,
                    RoomBlocks.Y, -4_999_992 - (cell / 8192) * 1024);
            if (data.contains(RoomLab.OWNER)) return new BlockPos(8 + (cell % 2048) * 1024,
                    RoomBlocks.Y, 8 + (cell / 2048) * 1024);
            if (data.contains("arena_chunks")) return new BlockPos(-15_999_992 + (cell % 200_000) * 128,
                    RoomBlocks.Y, -2_099_992 - (cell / 200_000) * 128);
            return new BlockPos(-15_999_992 + (cell % 400_000) * 80, RoomBlocks.Y, -280 - (cell / 400_000) * 80);
        }
        long roomSeed() { return seed ^ (0x9e3779b97f4a7c15L * depth); }
        boolean alive(int index) { return index >= 0 && index < size() && entry(index).state() == State.ALIVE; }

        boolean accepts(int index) {
            if (index < 0 || index >= size()) return false;
            State state = entry(index).state();
            return state == State.PENDING || state == State.ALIVE;
        }

        String bossStatus() {
            if (!type.equals("boss")) return "";
            boolean resolved = false;
            for (var entry : roster.entries) {
                if (!entry.spawn.profile().equals("boss")) continue;
                if (entry.state == State.ALIVE) return "首领存活";
                if (entry.state == State.RESOLVED) resolved = true;
            }
            return resolved ? "首领已击败" : "";
        }

        UUID enemyId(int index) {
            return new UUID(generation.getMostSignificantBits(), generation.getLeastSignificantBits() ^ index);
        }
    }

    private static final Codec<List<Room>> ROOMS = Room.CODEC.listOf();
    private static final SavedDataType<Encounters> TYPE = new SavedDataType<>(Identifier.parse("endless:encounters"),
            () -> new Encounters(List.of()), ROOMS.fieldOf("rooms").xmap(Encounters::new, data -> List.copyOf(data.rooms.values())).codec());

    private record Address(int slot, int depth) {}
    private final Map<Address, Room> rooms = new HashMap<>();
    private final Map<Long, Room> spatial = new HashMap<>();
    private final BitSet cells = new BitSet();

    private Encounters(List<Room> rooms) {
        for (Room room : rooms) index(room);
    }

    private void index(Room room) {
        rooms.put(new Address(room.slot(), room.depth()), room);
        if (room.data.contains("cell")) cells.set(room.data.getIntOr("cell", 0));
        var anchor = ChunkPos.containing(room.center());
        int radius = room.spatialRadius();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++)
            spatial.put(ChunkPos.pack(anchor.x()+x, anchor.z()+z), room);
    }

    int freeCell() { return cells.nextClearBit(0); }

    Room at(BlockPos pos) {
        return spatial.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
    }

    static Encounters of(ServerLevel level) {
        var storage = level.getDataStorage();
        var current = storage.get(TYPE);
        if (current != null) return current;
        // Before namespaced SavedData, this mod wrote its encounter ledger directly in the dimension's data directory.
        var directory = DimensionType.getStorageFolder(level.dimension(),level.getServer().getWorldPath(LevelResource.ROOT));
        var legacy = directory.resolve("data/endless_encounters.dat");
        if (Files.isRegularFile(legacy)) {
            try {
                var root = NbtIo.readCompressed(legacy,NbtAccounter.unlimitedHeap());
                var rooms = ROOMS.parse(NbtOps.INSTANCE,root.getCompoundOrEmpty("data").get("rooms")).getOrThrow();
                var migrated = new Encounters(rooms);
                storage.set(TYPE,migrated);
                return migrated;
            } catch (IOException failure) {
                throw new UncheckedIOException("Could not migrate encounter data " + legacy, failure);
            }
        }
        return storage.computeIfAbsent(TYPE);
    }

    Collection<Room> rooms() {
        return rooms.values();
    }

    Room get(int slot, int depth) {
        return rooms.get(new Address(slot, depth));
    }

    void put(Room room) {
        index(room);
        setDirty();
    }

    void remove(int slot, int depth) {
        Room room = rooms.remove(new Address(slot, depth));
        if (room == null) return;
        if (room.data.contains("cell")) cells.clear(room.data.getIntOr("cell", 0));
        var anchor = ChunkPos.containing(room.center());
        int radius = room.spatialRadius();
        for (int x=-radius; x<=radius; x++) for (int z=-radius;z<=radius;z++) spatial.remove(ChunkPos.pack(anchor.x()+x,anchor.z()+z),room);
        setDirty();
    }
}
