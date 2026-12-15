package dev.endless.housing;

import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import dev.endless.player.Emeralds;
import dev.endless.player.ExpeditionKit;
import dev.endless.run.RunStore;
import dev.endless.world.Hub;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;
import java.util.Set;

@EventBusSubscriber(modid = "endless")
public final class Homes {
    public static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION, Identifier.parse("endless:homes"));
    private static final String KEY = "endless:homestead";
    private static final int BASE = 64;
    private static final AttachmentType<Boolean> BUILT = AttachmentType.builder(() -> false)
            .serialize(new IAttachmentSerializer<Boolean>() {
                @Override public Boolean read(IAttachmentHolder holder, ValueInput input) {
                    // 1.21.1 saved a bare true. NeoForge invokes this reader only when the attachment key exists.
                    return input.getBooleanOr("built", true);
                }
                @Override public boolean write(Boolean built, ValueOutput output) {
                    if (built) output.putBoolean("built", true);
                    return built;
                }
            }).build();
    public record Room(int x, int z, Identifier template, int rotation) {}
    private Homes() {}

    @SubscribeEvent public static void registerChunkMarker(RegisterEvent event) {
        event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Identifier.parse("endless:home_built"), () -> BUILT);
    }

    private static CompoundTag home(ServerPlayer p) {
        return p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompoundOrEmpty(KEY);
    }
    private static void setHome(ServerPlayer p, CompoundTag home) {
        var data = p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        data.put(KEY, home);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }
    public static boolean owns(ServerPlayer p) { return home(p).getCompound("rooms").isPresent(); }
    public static boolean inHome(ServerPlayer p) { return p.level().dimension().equals(DIMENSION); }
    private static ServerLevel level(ServerPlayer p) {
        var level = p.level().getServer().getLevel(DIMENSION);
        if (level == null) throw new IllegalStateException("家园维度不可用");
        return level;
    }
    private static void accessible(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || (!Hub.inCamp(p) && !inHome(p))) throw new IllegalStateException("请先前往主城或自己的家园");
    }
    private static HomeTemplates.Template template(ServerPlayer p, Identifier id) {
        var template = HomeTemplates.catalog(p.level().getServer()).get(id);
        if (template == null) throw new IllegalStateException("房间模板暂不可用");
        var world = level(p);
        if (BASE < world.getMinY() || BASE + template.height() > world.getMaxY()+1)
            throw new IllegalStateException("房间模板超出家园的建筑高度");
        return template;
    }
    private static String key(int x, int z) { return x + "," + z; }
    private static CompoundTag encode(Room room) {
        var tag = new CompoundTag();
        tag.putInt("x", room.x()); tag.putInt("z", room.z());
        tag.putString("template", room.template().toString()); tag.putInt("rotation", room.rotation());
        return tag;
    }
    private static Room decode(CompoundTag tag) {
        return new Room(tag.getIntOr("x", 0), tag.getIntOr("z", 0), Identifier.parse(tag.getStringOr("template", "")), tag.getIntOr("rotation", 0));
    }
    public static Room roomAt(ServerPlayer p, int x, int z) {
        var tag = home(p).getCompoundOrEmpty("rooms").get(key(x, z));
        return tag instanceof CompoundTag data ? decode(data) : null;
    }
    public static List<Room> rooms(ServerPlayer p) {
        var rooms = home(p).getCompoundOrEmpty("rooms");
        return rooms.keySet().stream().map(k -> decode(rooms.getCompoundOrEmpty(k)))
                .sorted(Comparator.comparingInt(Room::z).thenComparingInt(Room::x)).toList();
    }
    public static Map<Identifier,Long> stock(ServerPlayer p) {
        var bag = home(p).getCompoundOrEmpty("stock");
        var result = new TreeMap<Identifier,Long>();
        for (String id : bag.keySet()) result.put(Identifier.parse(id), bag.getLongOr(id, 0L));
        return result;
    }
    public static long stock(ServerPlayer p, Identifier id) { return home(p).getCompoundOrEmpty("stock").getLongOr(id.toString(), 0L); }

    public static void buyHome(ServerPlayer p, RunStore store) {
        if (!Hub.inCamp(p) || !p.isAlive() || p.isSpectator() || store.active(p.getUUID()) != null)
            throw new IllegalStateException("请先前往主城");
        if (owns(p)) throw new IllegalStateException("已经拥有家园");
        var first = template(p, HomeTemplates.STARTER);
        if (Emeralds.balance(p, store) < first.starterPrice()) throw new IllegalStateException("绿宝石不足");
        var origin = HomeLand.of(p.level().getServer()).origin(level(p), p.getUUID());
        var home = new CompoundTag();
        home.putInt("origin_x", origin.x()); home.putInt("origin_z", origin.z());
        var rooms = new CompoundTag();
        rooms.put(key(0, 0), encode(new Room(0, 0, HomeTemplates.STARTER, 0)));
        home.put("rooms", rooms);
        home.put("stock", new CompoundTag());
        Emeralds.spend(p, store, first.starterPrice(), () -> setHome(p, home));
        materialize(p, roomAt(p, 0, 0));
    }
    public static void buyRoom(ServerPlayer p, RunStore store, Identifier id) {
        accessible(p);
        if (!dev.endless.player.Research.allowed(p, "decor", id)) throw new IllegalStateException("尚未解锁房间设计");
        if (!owns(p) || store.active(p.getUUID()) != null) throw new IllegalStateException("请先获得家园");
        if (HomeTemplates.STARTER.equals(id)) throw new IllegalStateException("主屋只能拥有一间");
        var template = template(p, id);
        var bag = home(p).getCompoundOrEmpty("stock");
        long count = Math.incrementExact(bag.getLongOr(id.toString(), 0L));
        Emeralds.spend(p, store, template.price(), () -> bag.putLong(id.toString(), count));
    }
    public static boolean available(ServerPlayer p, int x, int z) {
        var home = home(p);
        var rooms = home.getCompoundOrEmpty("rooms");
        if (rooms.isEmpty() || rooms.contains(key(x, z))) return false;
        long ax = (long)home.getIntOr("origin_x", 0) + x, az = (long)home.getIntOr("origin_z", 0) + z;
        return HomeLand.inBounds(level(p), ax, az) && HomeLand.of(p.level().getServer()).available(p.getUUID(), (int)ax, (int)az)
                && (rooms.contains(key(x-1,z)) || rooms.contains(key(x+1,z)) || rooms.contains(key(x,z-1)) || rooms.contains(key(x,z+1)));
    }
    public static void place(ServerPlayer p, Identifier id, int x, int z, int quarterTurns) {
        placeRoom(p, null, id, x, z, quarterTurns);
    }

    /** Pay and acquire the selected tile together. Old, prepaid rooms use their existing credit. */
    public static void confirmRoom(ServerPlayer p, RunStore store, Identifier id, int x, int z, int quarterTurns) {
        placeRoom(p, java.util.Objects.requireNonNull(store), id, x, z, quarterTurns);
    }

    private static void placeRoom(ServerPlayer p, RunStore store, Identifier id, int x, int z, int quarterTurns) {
        if (store == null) accessible(p);
        if (!owns(p) || !p.isAlive() || p.isSpectator()) throw new IllegalStateException("当前无法管理家园");
        if (HomeTemplates.STARTER.equals(id)) throw new IllegalStateException("主屋只能拥有一间");
        if (quarterTurns < 0 || quarterTurns > 3) throw new IllegalStateException("房间朝向无效");
        var template = template(p, id);
        var home = home(p);
        var bag = home.getCompoundOrEmpty("stock");
        long count = bag.getLongOr(id.toString(), 0L);
        if (count == 0 && !dev.endless.player.Research.allowed(p, "decor", id)) throw new IllegalStateException("尚未解锁房间设计");
        if (store == null && count <= 0) throw new IllegalStateException("没有待放置的这类房间");
        if (!available(p, x, z)) throw new IllegalStateException("请选择已有房间旁的空地块");
        var room = new Room(x, z, id, quarterTurns);
        Runnable claim = () -> {
            // Reserve across owners first. An interrupted reservation is reusable by this owner on retry.
            HomeLand.of(p.level().getServer()).extend(p.getUUID(), home.getIntOr("origin_x", 0) + x, home.getIntOr("origin_z", 0) + z);
            home.getCompoundOrEmpty("rooms").put(key(x, z), encode(room));
            if (count == 1) bag.remove(id.toString());
            else if (count > 1) bag.putLong(id.toString(), count - 1);
        };
        if (store == null) {
            claim.run();
            ExpeditionKit.savePlayer(p);
        } else {
            Emeralds.spend(p, store, count > 0 ? 0 : template.price(), claim);
        }
        // The saved deed can rebuild the chunk if the game closes before its blocks are saved.
        materialize(p, room);
    }
    public static BlockPos tileMin(ServerPlayer p, Room room) {
        var home = home(p);
        return new BlockPos((home.getIntOr("origin_x", 0) + room.x()) * 16, BASE, (home.getIntOr("origin_z", 0) + room.z()) * 16);
    }
    private static void materialize(ServerPlayer p, Room room) {
        var level = level(p);
        var pos = tileMin(p, room);
        // All blocks and this completion marker belong to one chunk. Never paste over a player's later edits.
        var chunk = level.getChunkAt(pos);
        if (!Boolean.TRUE.equals(chunk.getExistingDataOrNull(BUILT))) {
            template(p, room.template()).place(level, pos, room.rotation());
            chunk.setData(BUILT, true);
        }
    }
    public static Room standing(ServerPlayer p) { return inHome(p) ? atBlock(p, p.blockPosition()) : null; }
    static Room atBlock(ServerPlayer p, BlockPos pos) {
        var h = home(p);
        return roomAt(p, (pos.getX() >> 4) - h.getIntOr("origin_x", 0), (pos.getZ() >> 4) - h.getIntOr("origin_z", 0));
    }
    public static void enter(ServerPlayer p) { visit(p, 0, 0); }
    public static void visit(ServerPlayer p, int x, int z) {
        accessible(p);
        var room = roomAt(p, x, z);
        if (room == null) throw new IllegalStateException("房间不存在");
        materialize(p, room);
        var level = level(p);
        var pos = tileMin(p, room);
        var model = HomeTemplates.catalog(p.level().getServer()).get(room.template());
        var start = model == null ? fallbackArrival(level, pos) : model.arrival(level, pos, room.rotation());
        p.teleportTo(level, start.getX()+0.5, start.getY(), start.getZ()+0.5, Set.of(), p.getYRot(), 0, true);
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        p.setGameMode(GameType.ADVENTURE);
    }
    private static BlockPos fallbackArrival(ServerLevel level, BlockPos pos) {
        var desired = pos.offset(8,12,8);
        if (HomeTemplates.safeAt(level, desired)) return desired;
        BlockPos best = null;
        double distance = Double.POSITIVE_INFINITY;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            for (int y = level.getMinY()+1; y < level.getMaxY(); y++) {
                var candidate = new BlockPos(pos.getX()+x, y, pos.getZ()+z);
                double d = desired.distSqr(candidate);
                if (d < distance && HomeTemplates.safeAt(level, candidate)) { best = candidate; distance = d; }
            }
        }
        if (best == null) throw new IllegalStateException("该房间没有安全的落脚点");
        return best;
    }
    /** Called by the regular server tick. Only the owner's rooms are reachable. */
    public static void guard(ServerPlayer p) {
        if (!inHome(p) || !p.isAlive()) return;
        if (p.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) p.setGameMode(GameType.ADVENTURE);
        if (owns(p)) {
            var room = standing(p);
            try {
                if (room != null && p.getY() >= p.level().getMinY()) materialize(p, room);
                else enter(p);
                return;
            } catch (IllegalStateException unavailable) { /* A required pack or a safe landing may be unavailable. */ }
        }
        Hub.camp(p);
        p.setGameMode(GameType.ADVENTURE);
    }
}
