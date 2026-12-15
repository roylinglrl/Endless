package dev.endless.world;

import dev.endless.housing.SpongeRoom;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Block-only Sponge v3, in the same X/Z/Y order as the stage loader. */
final class StudioSchematic {
    static final int FLAGS=Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    static void place(ServerLevel level,BlockPos min,SpongeRoom room,boolean reset) {
        for(int z=0;z<room.length();z++) for(int x=0;x<room.width();x++) {
            int top=reset?Math.max(room.height(),height(level,min,x,z)):room.height();
            for(int y=0;y<top;y++) {
                var state=y<room.height()?room.stateAt(x,y,z):Blocks.AIR.defaultBlockState();
                if(!reset && state.isAir()) continue;
                var pos=min.offset(x,y,z);
                if(level.getBlockState(pos)!=state) level.setBlock(pos,state,FLAGS);
            }
        }
    }

    private static int height(ServerLevel level,BlockPos min,int x,int z) {
        return level.getHeight(Heightmap.Types.WORLD_SURFACE,min.getX()+x,min.getZ()+z)-min.getY();
    }

    static byte[] capture(ServerLevel level,BlockPos min,int w,int h,int l,int maxHeight) throws IOException {
        for(int z=0;z<l;z++) for(int x=0;x<w;x++) h=Math.max(h,height(level,min,x,z));
        if(h>maxHeight || w*h*l>262144) throw new IOException("Height "+h+" exceeds template limit");
        var palette=new LinkedHashMap<BlockState,Integer>();
        var data=new ByteArrayOutputStream(w*h*l);
        var pos=new BlockPos.MutableBlockPos();
        for(int y=0;y<h;y++) for(int z=0;z<l;z++) for(int x=0;x<w;x++) {
            var state=level.getBlockState(pos.setWithOffset(min,x,y,z));
            int index=palette.computeIfAbsent(state,k->palette.size());
            while(index>=128) {
                data.write((index & 127) | 128);
                index>>>=7;
            }
            data.write(index);
        }
        var ids=new CompoundTag();
        palette.forEach((state,index)->ids.putInt(BlockStateParser.serialize(state),index));
        var blocks=new CompoundTag();
        blocks.put("Palette",ids);
        blocks.putByteArray("Data",data.toByteArray());
        blocks.put("BlockEntities",new ListTag());
        var schematic=new CompoundTag();
        schematic.putInt("Version",3);
        schematic.putInt("DataVersion",SharedConstants.getCurrentVersion().dataVersion().version());
        schematic.putShort("Width",(short)w);
        schematic.putShort("Height",(short)h);
        schematic.putShort("Length",(short)l);
        schematic.putIntArray("Offset",new int[3]);
        schematic.put("Blocks",blocks);
        var root=new CompoundTag();
        root.put("Schematic",schematic);
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(root,bytes);
        return bytes.toByteArray();
    }
}
