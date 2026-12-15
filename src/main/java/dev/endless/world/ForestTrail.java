package dev.endless.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

final class ForestTrail {
    static final int HEIGHT = 17;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    static boolean forest(Encounters.Room room) { return "forest".equals(room.data().getStringOr("theme","")); }
    static void clear(ServerLevel level, Encounters.Room room) {
        var center=room.center();
        int r=room.radius();
        if (forest(room)) for(var p : BlockPos.betweenClosed(center.offset(-r,RoomBlocks.HEIGHT+1,-r),center.offset(r,HEIGHT,r)))
            if(!level.getBlockState(p).isAir()) put(level,p,Blocks.AIR);
        if (!room.data().contains("trail_lane")) return;
        for(int x : new int[]{-10,10}) for(int dx=-2;dx<=2;dx++) for(int y=0;y<=1;y++)
            put(level,center.offset(x+dx,y,r+1),Blocks.AIR);
    }
    private static void put(ServerLevel level,BlockPos p,Block block) { level.setBlock(p,block.defaultBlockState(),FLAGS); }
    private ForestTrail() {}
}
