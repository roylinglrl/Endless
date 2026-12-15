package dev.endless.housing;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.minecraft.core.registries.BuiltInRegistries;

@EventBusSubscriber(modid = "endless")
public final class HomeTemplates {
    public static final Identifier STARTER = Identifier.fromNamespaceAndPath("endless", "home");
    private static final FileToIdConverter ROOMS = FileToIdConverter.json("endless/home_rooms");
    private static final FileToIdConverter SCHEMATICS = new FileToIdConverter("endless/home_schematics", ".schem");
    private static final Map<ReloadableServerResources, Map<Identifier, Template>> CATALOGS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private record Definition(String name, Identifier schematic, int starterPrice, int price, BlockPos arrival) {
        static final Codec<Definition> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(Definition::name),
                Identifier.CODEC.fieldOf("schematic").forGetter(Definition::schematic),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("starter_price", 1).forGetter(Definition::starterPrice),
                Codec.intRange(1, Integer.MAX_VALUE).fieldOf("price").forGetter(Definition::price),
                BlockPos.CODEC.fieldOf("arrival").forGetter(Definition::arrival)
        ).apply(i, Definition::new));
    }

    public static final class Template {
        private final Definition definition;
        private final SpongeRoom room;
        private final RoomModel model;

        private Template(Definition definition, SpongeRoom room) {
            this.definition = definition;
            this.room = room;
            this.model = room.model();
            if (definition.name().isBlank() || !room.safeArrival(definition.arrival()))
                throw new IllegalArgumentException("Expected a name and a safe local arrival position");
        }

        public String name() { return definition.name(); }
        public int price() { return definition.price(); }
        public int starterPrice() { return definition.starterPrice(); }
        public int[] previewColors() { return room.previewColors(); }
        public int height() { return room.height(); }
        public RoomModel model() { return model; }

        public void place(ServerLevel level, BlockPos tileMin, int quarterTurns) {
            room.place(level, tileMin, turn(quarterTurns));
        }

        /** Returns the block containing the player's feet, also after changes to the building. */
        public BlockPos arrival(ServerLevel level, BlockPos tileMin, int quarterTurns) {
            var preferred = tileMin.offset(rotate(definition.arrival(), turn(quarterTurns)));
            if (safeAt(level, preferred)) return preferred;
            BlockPos nearest = null;
            double distance = Double.POSITIVE_INFINITY;
            for (var pos : BlockPos.betweenClosed(tileMin.above(), tileMin.offset(15, room.height(), 15))) {
                double candidate = preferred.distSqr(pos);
                if (candidate < distance && safeAt(level, pos)) {
                    distance = candidate;
                    nearest = pos.immutable();
                }
            }
            if (nearest == null) throw new IllegalStateException("房间中没有安全的落脚位置");
            return nearest;
        }
    }

    private static Rotation turn(int quarterTurns) {
        return switch (quarterTurns) {
            case 0 -> Rotation.NONE;
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> throw new IllegalArgumentException("Expected a rotation from 0 to 3");
        };
    }

    static BlockPos rotate(BlockPos pos, Rotation turn) {
        int x = pos.getX(), z = pos.getZ(), y = pos.getY();
        return switch (turn) {
            case NONE -> pos;
            case CLOCKWISE_90 -> new BlockPos(15 - z, y, x);
            case CLOCKWISE_180 -> new BlockPos(15 - x, y, 15 - z);
            case COUNTERCLOCKWISE_90 -> new BlockPos(z, y, 15 - x);
        };
    }

    static boolean floor(BlockState state, BlockGetter level, BlockPos pos) {
        return (state.isFaceSturdy(level, pos, Direction.UP) || state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND)) && !state.is(Blocks.MAGMA_BLOCK)
                && !state.is(Blocks.CAMPFIRE) && !state.is(Blocks.SOUL_CAMPFIRE) && !state.is(Blocks.CACTUS);
    }

    static boolean clear(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty()
                && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE)
                && !state.is(Blocks.POWDER_SNOW) && !state.is(Blocks.SWEET_BERRY_BUSH)
                && !state.is(Blocks.WITHER_ROSE) && !state.is(Blocks.NETHER_PORTAL) && !state.is(Blocks.END_PORTAL);
    }

    static boolean safeAt(ServerLevel level, BlockPos pos) {
        return floor(level.getBlockState(pos.below()), level, pos.below())
                && clear(level.getBlockState(pos), level, pos) && clear(level.getBlockState(pos.above()), level, pos.above());
    }

    public static Map<Identifier, Template> catalog(MinecraftServer server) {
        return CATALOGS.getOrDefault(server.getServerResources().managers(), Map.of());
    }

    @SubscribeEvent public static void register(AddServerReloadListenersEvent event) {
        var serverResources = event.getServerResources();
        var blocks = BuiltInRegistries.BLOCK;
        event.addListener(Identifier.parse("endless:home_templates"), new SimplePreparableReloadListener<Map<Identifier, Template>>() {
            @Override protected Map<Identifier, Template> prepare(ResourceManager manager, ProfilerFiller profiler) {
                var templates = new TreeMap<Identifier, Template>();
                var loaded = new HashMap<Identifier, SpongeRoom>();
                for (var packs : ROOMS.listMatchingResourceStacks(manager).entrySet()) {
                    var id = ROOMS.fileToId(packs.getKey());
                    for (var resource : packs.getValue().reversed()) {
                        try (var reader = resource.openAsReader()) {
                            var definition = Definition.CODEC.parse(JsonOps.INSTANCE, GsonHelper.parse(reader)).getOrThrow();
                            var room = loaded.get(definition.schematic());
                            if (room == null) {
                                room = read(manager, blocks, definition.schematic());
                                loaded.put(definition.schematic(), room);
                            }
                            templates.put(id, new Template(definition, room));
                            break;
                        } catch (RuntimeException | IOException ex) {
                            LogUtils.getLogger().error("Invalid home room {} from {}: {}", id, resource.sourcePackId(), ex.getMessage());
                        }
                    }
                }
                return Collections.unmodifiableMap(templates);
            }

            @Override protected void apply(Map<Identifier, Template> rooms, ResourceManager manager, ProfilerFiller profiler) {
                CATALOGS.put(serverResources, rooms);
            }
        });
    }

    private static SpongeRoom read(ResourceManager manager, HolderLookup<Block> blocks, Identifier id) throws IOException {
        for (var candidate : manager.getResourceStack(SCHEMATICS.idToFile(id)).reversed()) {
            try (var stream = candidate.open()) {
                return SpongeRoom.read(stream, blocks);
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().error("Invalid home schematic {} from {}: {}", id, candidate.sourcePackId(), e.getMessage());
            }
        }
        throw new IOException("No valid schematic for " + id);
    }

    private HomeTemplates() {}
}
