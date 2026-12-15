package dev.endless.world;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

final class WoodlandRoute {
    static final int LEGACY_STEP=144;
    static final int FLAGS=Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    static void clear(ServerLevel level,Encounters.Room room){
        var c=room.center();
        int half=room.groveStep()/2;
        for(int x=-half;x<half;x++)for(int z=-half;z<half;z++){
            int wx=c.getX()+x,wz=c.getZ()+z;
            int top=Math.min(c.getY()+65,level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,wx,wz));
            for(int y=top-1;y>=c.getY()-7;y--){
                var p=new BlockPos(wx,y,wz);
                if(!level.isEmptyBlock(p))level.setBlock(p,Blocks.AIR.defaultBlockState(),FLAGS);
            }
        }
    }
    private WoodlandRoute(){}
}
