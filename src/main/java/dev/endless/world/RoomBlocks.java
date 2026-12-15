package dev.endless.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

final class RoomBlocks {
    static final int Y = 80;
    static final int RADIUS = 23;
    static final int HEIGHT = 7;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    static BlockPos center(int slot, int depth) {
        // 3x3 chunks per room. All positive int slots fit inside the vanilla world border.
        return new BlockPos(280 + (slot % 32768) * 640 + depth * 80, Y, 280 + (slot / 32768) * 384);
    }

    static Block padBlock(int pad) {
        return pad == 1 ? Blocks.CONCRETE.cyan() : pad == 2 ? Blocks.CONCRETE.orange() : Blocks.CONCRETE.lime();
    }

    static void clear(ServerLevel level, BlockPos center,int radius) {
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, 0, -radius),
                center.offset(radius, HEIGHT, radius))) {
            if (!level.getBlockState(pos).isAir()) set(level, pos, Blocks.AIR);
        }
    }

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), FLAGS);
    }
}
