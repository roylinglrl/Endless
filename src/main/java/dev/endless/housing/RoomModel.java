package dev.endless.housing;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Immutable block geometry of a 16 by 16 parcel. No container contents or other entity NBT are transmitted. */
public final class RoomModel {
    private static final int MAX_HEIGHT = 384;
    private final BlockState[] states;
    private final int floorY;
    private final int hash;
    private final int minY, maxY;

    RoomModel(BlockState[] states, int floorY) {
        this.states = states;
        this.floorY = floorY;
        this.hash = 31 * Arrays.hashCode(states) + floorY;
        int first = 0, last = states.length - 1;
        while (first <= last && states[first].isAir()) first++;
        while (last >= first && states[last].isAir()) last--;
        this.minY = first > last ? floorY : first >>> 8;
        this.maxY = first > last ? floorY + 1 : (last >>> 8) + 1;
    }

    public int height() { return states.length >>> 8; }
    public int floorY() { return floorY; }
    public int minY() { return minY; }
    public int maxY() { return maxY; }
    public BlockState state(int x, int y, int z) {
        if (x < 0 || x >= 16 || z < 0 || z >= 16 || y < 0 || y >= height()) return Blocks.AIR.defaultBlockState();
        return states[(y << 8) | (z << 4) | x];
    }

    public static RoomModel capture(ServerLevel level, BlockPos min, int height, int floorY) {
        if (height < 1 || height > MAX_HEIGHT) throw new IllegalArgumentException("Invalid home model height");
        var chunk = level.getChunkAt(min);
        var states = new BlockState[height * 256];
        var pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < states.length; i++) {
            pos.set(min.getX() + (i & 15), min.getY() + (i >>> 8), min.getZ() + ((i >>> 4) & 15));
            states[i] = chunk.getBlockState(pos);
        }
        return new RoomModel(states, floorY);
    }

    @Override public int hashCode() { return hash; }
    @Override public boolean equals(Object o) {
        return o == this || o instanceof RoomModel other && hash == other.hash && floorY == other.floorY
                && Arrays.equals(states, other.states);
    }

    public static final StreamCodec<ByteBuf, RoomModel> STREAM_CODEC = StreamCodec.of(RoomModel::encode, RoomModel::decode);

    private static void encode(ByteBuf buf, RoomModel model) {
        VarInt.write(buf, model.height());
        VarInt.write(buf, model.floorY);
        Map<BlockState, Integer> palette = new LinkedHashMap<>();
        for (var state : model.states) palette.computeIfAbsent(state, key -> palette.size());
        VarInt.write(buf, palette.size());
        for (var state : palette.keySet()) VarInt.write(buf, Block.getId(state));
        for (int i = 0; i < model.states.length;) {
            var state = model.states[i];
            int end = i + 1;
            while (end < model.states.length && model.states[end] == state) end++;
            VarInt.write(buf, palette.get(state));
            VarInt.write(buf, end - i);
            i = end;
        }
    }

    private static RoomModel decode(ByteBuf buf) {
        int height = VarInt.read(buf);
        int floorY = VarInt.read(buf);
        int count = VarInt.read(buf);
        if (height < 1 || height > MAX_HEIGHT || floorY < -MAX_HEIGHT || floorY > MAX_HEIGHT || count < 1 || count > height * 256)
            throw new DecoderException("Invalid home model dimensions or palette");
        var palette = new BlockState[count];
        for (int i = 0; i < count; i++) palette[i] = Block.stateById(VarInt.read(buf));
        var states = new BlockState[height * 256];
        for (int i = 0; i < states.length;) {
            int type = VarInt.read(buf), run = VarInt.read(buf);
            if (type < 0 || type >= count || run <= 0 || run > states.length - i) throw new DecoderException("Invalid home model span");
            Arrays.fill(states, i, i + run, palette[type]);
            i += run;
        }
        return new RoomModel(states, floorY);
    }
}
