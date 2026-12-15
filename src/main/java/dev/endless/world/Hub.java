package dev.endless.world;

import dev.endless.CampTravel;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.minecraft.world.level.block.entity.SignTextSlot;

public final class Hub {
    public static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath("endless", "port"));
    // Keep both previous dimensions intact, including player-built structures.
    private static final ResourceKey<Level> OLD_HARBOR = ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath("endless", "harbor"));
    private static final ResourceKey<Level> OLD_HUB = ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath("endless", "hub"));
    // The preset's named biome source uses the vanilla overworld parameter list.
    private static final ResourceKey<MultiNoiseBiomeSourceParameterList> ENDLESS_OVERWORLD = ResourceKey.create(
            Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST, Identifier.fromNamespaceAndPath("endless", "overworld"));
    private static final String VISITED = "endless_hub_visited";
    private static final BlockPos PLAZA = new BlockPos(0, HarborTerrain.BASE, 0);
    private static final BlockPos TALENT_DESK = PLAZA.offset(4, 1, 5);
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final BlockPos STATION_SEAL = PLAZA.below(10);
    private record Station(String id, BlockPos counter, int rotation, Block block) {}
    private static final List<Station> STATIONS = List.of(
            new Station("start", PLAZA.offset(0,1,12), 8, Blocks.CHISELED_STONE_BRICKS),
            new Station("party", PLAZA.offset(12,1,0), 4, Blocks.CARTOGRAPHY_TABLE),
            new Station("codex", PLAZA.offset(-12,1,0), 12, Blocks.BOOKSHELF),
            new Station("home", PLAZA.offset(0,1,-12), 0, Blocks.CHISELED_QUARTZ_BLOCK),
            new Station("talents", TALENT_DESK, 6, Blocks.SMITHING_TABLE));

    private Hub() {}

    public static boolean inCamp(ServerPlayer player) {
        return player.level().dimension().equals(DIMENSION);
    }

    private static boolean isEndlessPreset(MinecraftServer server) {
        return server.overworld().getChunkSource().getGenerator().getBiomeSource() instanceof MultiNoiseBiomeSource noise
                && noise.stable(ENDLESS_OVERWORLD);
    }

    public static void onLogin(ServerPlayer player) {
        if (player.level().dimension().equals(OLD_HUB) || player.level().dimension().equals(OLD_HARBOR)) {
            camp(player);
            return;
        }
        if (inCamp(player) && (!built(player.level()) || !player.level().noCollision(player,player.getBoundingBox())))
            camp(player);
        if (!isEndlessPreset(player.level().getServer())) return;
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (data.getBooleanOr(VISITED, false)) return;
        arrive(player);
        // CampTravel may have created the persisted compound during arrival.
        var persisted = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        persisted.putBoolean(VISITED, true);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }

    public static void onRespawn(ServerPlayer player) {
        if (inCamp(player) && CampTravel.hasOrigin(player)) player.setGameMode(GameType.ADVENTURE);
    }

    public static void respawnPosition(PlayerRespawnPositionEvent event) {
        if (event.isFromEndFight() || !(event.getEntity() instanceof ServerPlayer player) || !CampTravel.hasOrigin(player)) return;
        ServerLevel hub = prepare(player.level().getServer());
        event.setTeleportTransition(new TeleportTransition(hub, Vec3.atBottomCenterOf(PLAZA.above()), Vec3.ZERO,
                0, 0, TeleportTransition.DO_NOTHING));
    }

    private static void arrive(ServerPlayer player) {
        if (!inCamp(player)) CampTravel.remember(player);
        camp(player);
        player.setGameMode(GameType.ADVENTURE);
    }

    public static void camp(ServerPlayer player) {
        ServerLevel level = prepare(player.level().getServer());
        player.stopRiding();
        if (!player.teleportTo(level, PLAZA.getX() + 0.5, PLAZA.getY() + 1, PLAZA.getZ() + 0.5,
                Set.of(), 0, 0, true)) throw new IllegalStateException("进入主城失败");
        player.setDeltaMovement(0, 0, 0);
        player.resetFallDistance();
    }

    private static ServerLevel prepare(MinecraftServer server) {
        ServerLevel level = server.getLevel(DIMENSION);
        if (level == null) throw new IllegalStateException("主城维度不可用");
        if (!built(level)) installStations(level);
        return level;
    }

    public static String station(ServerPlayer player, BlockPos clicked) {
        if (!inCamp(player)) return "";
        for (Station station : STATIONS) {
            BlockPos counter = station.counter();
            if ((clicked.equals(counter) || clicked.equals(counter.above()))
                    && player.level().getBlockState(counter).is(station.block())) return station.id();
        }
        return "";
    }

    private static boolean built(ServerLevel level) {
        return level.getBlockState(STATION_SEAL).is(Blocks.REINFORCED_DEEPSLATE);
    }

    // The coastline is generated with its chunks. Only sign block entities need the live level.
    private static void installStations(ServerLevel level) {
        for (var station : STATIONS) {
            level.setBlock(station.counter(),station.block().defaultBlockState(),FLAGS);
            stationSign(level,station.counter().above(),station.rotation(),station.id());
        }
        level.setBlock(PLAZA, Blocks.LODESTONE.defaultBlockState(), FLAGS);
        level.setBlock(STATION_SEAL, Blocks.REINFORCED_DEEPSLATE.defaultBlockState(), FLAGS);
    }

    private static void stationSign(ServerLevel level, BlockPos pos, int rotation, String id) {
        level.setBlock(pos, Blocks.SPRUCE_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation), FLAGS);
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            var label = SignText.EMPTY.asMutable().setLine(1, Component.translatable("endless.station." + id))
                    .setColor(DyeColor.WHITE).setTextGlowing(true).asImmutable();
            sign.setText(label, SignTextSlot.FRONT);
            sign.setText(label, SignTextSlot.BACK);
            sign.setWaxed(true);
        }
    }
}
