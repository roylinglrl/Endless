package dev.endless.world;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

final class DamageRange {
    static final String TYPE = "damage_test";
    static final BlockPos ENTRANCE = new BlockPos(0, 1, -16);
    static final List<BlockPos> TARGETS = List.of(
            new BlockPos(0, 1, -13),
            new BlockPos(-6, 1, 2),
            new BlockPos(6, 1, 12),
            new BlockPos(9, 1, 12));

    private static final int HALF_WIDTH = 14;
    private static final int ENTRANCE_WALL = -21;
    private static final int BACK_WALL = 19;

    private DamageRange() {}

    static boolean contains(BlockPos offset) {
        return Math.abs(offset.getX()) <= HALF_WIDTH && offset.getZ() >= ENTRANCE_WALL && offset.getZ() <= BACK_WALL
                && offset.getY() >= 0 && offset.getY() <= RoomBlocks.HEIGHT + 12;
    }

    static void build(ServerLevel level, Encounters.Room room) {
        var center = room.center();
        for (int x = -HALF_WIDTH; x <= HALF_WIDTH; x++) {
            for (int z = ENTRANCE_WALL; z <= BACK_WALL; z++) {
                boolean side = Math.abs(x) == HALF_WIDTH;
                boolean end = z == ENTRANCE_WALL || z == BACK_WALL;
                var floor = center.offset(x, 0, z);
                if (side || end) {
                    boolean pillar = (side && (z - ENTRANCE_WALL) % 5 == 0) || (end && (x + HALF_WIDTH) % 7 == 0);
                    put(level, floor, Blocks.TUFF_BRICKS);
                    put(level, floor.above(), Blocks.TUFF_BRICKS);
                    put(level, floor.above(2), Blocks.POLISHED_TUFF);
                    if (pillar) {
                        put(level, floor.above(3), Blocks.OCHRE_FROGLIGHT);
                        put(level, floor.above(4), Blocks.CHISELED_TUFF_BRICKS);
                    }
                } else {
                    put(level, floor, floorTile(x, z));
                }
            }
        }

        for (var target : TARGETS) {
            var base = center.offset(target).below();
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                put(level, base.offset(x, 0, z), Blocks.CUT_RED_SANDSTONE);
            }
            put(level, base, Blocks.TARGET);
            // Leave the melee bay open so it does not obstruct shots towards the two distant bays.
            if (target.getZ() < 0) continue;
            var board = base.south(2);
            for (int x = -1; x <= 1; x++) for (int y = 1; y <= 3; y++) {
                put(level, board.offset(x, y, 0), x == 0 && y == 2 ? Blocks.TARGET : Blocks.CUT_SANDSTONE);
            }
        }
    }

    private static Block floorTile(int x, int z) {
        if (Math.abs(x) == 4 && Math.floorMod(z, 8) == 0) return Blocks.OCHRE_FROGLIGHT;
        if (z == ENTRANCE.getZ() && Math.abs(x) <= 11) return Blocks.CALCITE;
        if (Math.abs(x) == 3 || Math.abs(x) == 11) return Blocks.POLISHED_TUFF;
        if (Math.abs(x) == 12 && Math.floorMod(z - ENTRANCE.getZ(), 5) == 0) return Blocks.CALCITE;
        return Math.abs(x) < 11 ? Blocks.SMOOTH_STONE : Blocks.TUFF_BRICKS;
    }

    private static void put(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }
}
