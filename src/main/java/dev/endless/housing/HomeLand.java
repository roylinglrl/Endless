package dev.endless.housing;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.LevelResource;

/** A world-wide index prevents overlapping properties, including properties whose owners are offline. */
final class HomeLand {
    record Claim(int x, int z, UUID owner, boolean origin) {}
    private record Saved(int version, long next, List<Claim> tiles) {}
    private static final Map<MinecraftServer, HomeLand> LOADED = new WeakHashMap<>();
    private static final Gson JSON = new Gson();
    private final Path file;
    private final Map<Long, Claim> tiles = new HashMap<>();
    private final Map<UUID, Claim> origins = new HashMap<>();
    private long next;

    static HomeLand of(MinecraftServer server) {
        return LOADED.computeIfAbsent(server, s -> new HomeLand(s.getWorldPath(LevelResource.ROOT).resolve("data/endless/home-land.json")));
    }

    private HomeLand(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        try (var reader = Files.newBufferedReader(file)) {
            var saved = JSON.fromJson(reader, Saved.class);
            if (saved == null || saved.version() != 1 || saved.next() < 0 || saved.tiles() == null)
                throw new IllegalArgumentException("Unknown or incomplete land index");
            next = saved.next();
            for (var claim : saved.tiles()) {
                if (claim.owner() == null || tiles.put(ChunkPos.pack(claim.x(), claim.z()), claim) != null
                        || (claim.origin() && origins.put(claim.owner(), claim) != null))
                    throw new IllegalArgumentException("Duplicate or incomplete land claim");
            }
        } catch (RuntimeException | IOException e) {
            throw new IllegalStateException("无法读取家园地块存档", e);
        }
    }

    boolean available(UUID owner, int x, int z) {
        var existing = tiles.get(ChunkPos.pack(x, z));
        return existing == null || existing.owner().equals(owner);
    }

    UUID ownerAt(BlockPos pos) {
        var claim = tiles.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
        return claim == null ? null : claim.owner();
    }

    static boolean inBounds(ServerLevel level, long x, long z) {
        if (Math.abs(x) > 1_875_000L || Math.abs(z) > 1_875_000L) return false;
        var min = new BlockPos((int)x * 16, 64, (int)z * 16);
        return level.getWorldBorder().isWithinBounds(min) && level.getWorldBorder().isWithinBounds(min.offset(15, 0, 15));
    }

    Claim origin(ServerLevel level, UUID owner) {
        var held = origins.get(owner);
        if (held != null) return held;
        var border = level.getWorldBorder();
        int spacing = Math.clamp((int)(border.getSize() / 128), 1, 256);
        int centerX = Math.floorDiv((int)Math.floor(border.getCenterX()), 16);
        int centerZ = Math.floorDiv((int)Math.floor(border.getCenterZ()), 16);
        // Place new arrivals on a square spiral; expansion only stops at occupied land or the world border.
        long radius = 1 + (long)Math.ceil(border.getSize() / (32 * spacing));
        long diameter = radius * 2 + 1;
        long capacity = diameter * diameter;
        for (long i = 0; i < capacity; i++) {
            long n = (next + i) % capacity;
            int ring = (int)Math.ceil((Math.sqrt(n + 1) - 1) / 2);
            int side = 2 * ring;
            long offset = (long)(2 * ring + 1) * (2 * ring + 1) - 1 - n;
            int dx, dz;
            if (offset < side) { dx = ring - (int)offset; dz = -ring; }
            else if (offset < 2L * side) { dx = -ring; dz = -ring + (int)(offset - side); }
            else if (offset < 3L * side) { dx = -ring + (int)(offset - 2L * side); dz = ring; }
            else { dx = ring; dz = ring - (int)(offset - 3L * side); }
            int x = centerX + dx * spacing, z = centerZ + dz * spacing;
            if (inBounds(level, x, z) && !tiles.containsKey(ChunkPos.pack(x, z))) {
                var claim = new Claim(x, z, owner, true);
                reserve(claim, n + 1);
                return claim;
            }
        }
        throw new IllegalStateException("世界边界内没有空闲的家园起始地块");
    }

    void extend(UUID owner, int x, int z) {
        var old = tiles.get(ChunkPos.pack(x, z));
        if (old != null) {
            if (!old.owner().equals(owner)) throw new IllegalStateException("该地块已被占用");
            return;
        }
        reserve(new Claim(x, z, owner, false), next);
    }

    private void reserve(Claim claim, long newNext) {
        long key = ChunkPos.pack(claim.x(), claim.z());
        tiles.put(key, claim);
        try {
            Files.createDirectories(file.getParent());
            var tmp = Files.createTempFile(file.getParent(), ".home-land-", ".tmp");
            try {
                try (var channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                    var bytes = StandardCharsets.UTF_8.encode(JSON.toJson(new Saved(1, newNext, List.copyOf(tiles.values()))));
                    while (bytes.hasRemaining()) channel.write(bytes);
                    channel.force(true);
                }
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(tmp); }
        } catch (IOException | RuntimeException e) {
            tiles.remove(key);
            throw new IllegalStateException("无法保存家园地块", e);
        }
        if (claim.origin()) origins.put(claim.owner(), claim);
        next = newNext;
    }
}
