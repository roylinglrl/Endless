package dev.endless.housing;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.DSL;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Dynamic;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.StringJoiner;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.ListTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

/** Sponge v2/v3 block schematics with coordinates relative to the selected room, not the WorldEdit cursor. */
public final class SpongeRoom {
    private final int width, length;
    private final BlockState[] states;
    private final Map<Integer, CompoundTag> blockEntities;
    private final int[] preview = new int[256];

    private SpongeRoom(BlockState[] states, Map<Integer, CompoundTag> blockEntities, int width, int length) {
        this.width = width;
        this.length = length;
        this.states = states;
        this.blockEntities = blockEntities;
        for (int i = width == 16 && length == 16 ? states.length - 1 : -1; i >= 0; i--) {
            if (preview[i & 255] != 0 || states[i].isAir()) continue;
            var color = states[i].getMapColor(EmptyBlockGetter.INSTANCE, pos(i));
            if (color != MapColor.NONE) preview[i & 255] = color.col == 0 ? 1 : color.col;
        }
    }

    int[] previewColors() { return preview.clone(); }
    public int width() { return width; }
    public int length() { return length; }
    public int height() { return states.length / (width * length); }
    public BlockState stateAt(int x,int y,int z) {
        return states[(y*length+z)*width+x];
    }
    RoomModel model() { return new RoomModel(states, 11); }
    private static int index(BlockPos p) { return p.getY() * 256 + p.getZ() * 16 + p.getX(); }
    private BlockPos pos(int i) { return new BlockPos(i % width, i / (width * length), (i / width) % length); }

    boolean safeArrival(BlockPos p) {
        if (p.getX() < 0 || p.getX() > 15 || p.getZ() < 0 || p.getZ() > 15 || p.getY() < 1 || p.getY() >= height()) return false;
        var empty = EmptyBlockGetter.INSTANCE;
        int i = index(p);
        return HomeTemplates.floor(states[i-256], empty, p.below()) && HomeTemplates.clear(states[i], empty, p)
                && (i + 256 >= states.length || HomeTemplates.clear(states[i+256], empty, p.above()));
    }

    private static CompoundTag upgrade(DSL.TypeReference type, CompoundTag tag, int sourceVersion, int currentVersion) {
        if (sourceVersion == currentVersion) return tag;
        return (CompoundTag) DataFixers.getDataFixer().update(type, new Dynamic<>(NbtOps.INSTANCE, tag), sourceVersion, currentVersion).getValue();
    }

    // WorldEdit stores the block state as text. Supply Minecraft's source-version schema to its data fixer.
    private static String upgradeState(String state, int sourceVersion, int currentVersion) throws IOException {
        if (sourceVersion == currentVersion) return state;
        var tag = new CompoundTag();
        int bracket = state.indexOf('[');
        boolean oldNames = sourceVersion < 5006; // BlockStateFieldNamesFix changed Name/Properties to id/properties.
        tag.putString(oldNames ? "Name" : "id", bracket < 0 ? state : state.substring(0, bracket));
        if (bracket >= 0) {
            if (!state.endsWith("]")) throw new IOException("Malformed block state " + state);
            var properties = new CompoundTag();
            String fields = state.substring(bracket + 1, state.length() - 1);
            if (!fields.isEmpty()) for (String field : fields.split(",", -1)) {
                int equals = field.indexOf('=');
                if (equals < 1 || equals == field.length() - 1) throw new IOException("Malformed block property in " + state);
                properties.putString(field.substring(0, equals), field.substring(equals + 1));
            }
            tag.put(oldNames ? "Properties" : "properties", properties);
        }
        var fixed = upgrade(References.BLOCK_STATE, tag, sourceVersion, currentVersion);
        String id = fixed.getString("id").orElseThrow(() -> new IOException("Could not upgrade block state " + state));
        var properties = fixed.getCompoundOrEmpty("properties");
        if (properties.isEmpty()) return id;
        var result = new StringJoiner(",", id + "[", "]");
        for (String key : properties.keySet()) result.add(key + "=" + properties.getStringOr(key, ""));
        return result.toString();
    }

    static SpongeRoom read(InputStream stream, HolderLookup<Block> blocks) throws IOException {
        return read(stream, blocks, 0);
    }
    public static SpongeRoom readFeature(InputStream stream, HolderLookup<Block> blocks) throws IOException {
        return read(stream, blocks, 32);
    }
    public static SpongeRoom readStage(InputStream stream, HolderLookup<Block> blocks) throws IOException {
        return read(stream, blocks, 96);
    }
    private static SpongeRoom read(InputStream stream, HolderLookup<Block> blocks, int limit) throws IOException {
        var root = NbtIo.readCompressed(stream, NbtAccounter.create(16L * 1024 * 1024));
        var schem = root.getCompound("Schematic").orElse(root);
        int version = schem.getIntOr("Version", 0);
        if (version != 2 && version != 3) throw new IOException("Expected Sponge schematic version 2 or 3");
        int currentVersion = SharedConstants.getCurrentVersion().dataVersion().version();
        int sourceVersion = schem.getInt("DataVersion").orElseThrow(() -> new IOException("Missing schematic DataVersion"));
        if (sourceVersion < 0 || sourceVersion > currentVersion) throw new IOException("Unsupported schematic DataVersion " + sourceVersion);
        int height = Short.toUnsignedInt(schem.getShortOr("Height", (short)0));
        int width = schem.getShortOr("Width", (short)0), length = schem.getShortOr("Length", (short)0);
        if (limit>0 ? width < 1 || width > limit || length < 1 || length > limit || height < 1 || height > limit || width*length*height>262144
                : width != 16 || length != 16 || height < 1 || height > 384)
            throw new IOException("Invalid schematic dimensions " + width + " x " + height + " x " + length);
        var container = version == 3 ? schem.getCompoundOrEmpty("Blocks") : schem;
        var palette = container.getCompoundOrEmpty("Palette");
        var lookup = new HashMap<Integer, BlockState>();
        for (String key : palette.keySet()) {
            int id = palette.getIntOr(key, -1);
            if (id < 0 || lookup.containsKey(id)) throw new IOException("Invalid palette index");
            try {
                lookup.put(id, BlockStateParser.parseForBlock(blocks, upgradeState(key, sourceVersion, currentVersion), false).blockState());
            } catch (CommandSyntaxException ex) { throw new IOException("Unknown block state " + key, ex); }
        }
        byte[] data = container.getByteArray(version == 3 ? "Data" : "BlockData").orElseGet(() -> new byte[0]);
        BlockState[] states = new BlockState[height * width * length];
        int cursor = 0;
        for (int i = 0; i < states.length; i++) {
            int id = 0;
            for (int shift = 0; ; shift += 7) {
                if (cursor >= data.length || shift > 28) throw new IOException("Malformed palette varint");
                int part = data[cursor++] & 255;
                if (shift == 28 && (part & 248) != 0) throw new IOException("Palette index overflow");
                id |= (part & 127) << shift;
                if ((part & 128) == 0) break;
            }
            if ((states[i] = lookup.get(id)) == null) throw new IOException("Undefined palette index " + id);
        }
        if (cursor != data.length) throw new IOException("Block stream exceeds room dimensions");
        var tileBlocks = new ListTag();
        for (var tag : container.getListOrEmpty("BlockEntities")) {
            var record = (CompoundTag)tag;
            int[] xyz = record.getIntArray("Pos").orElseGet(() -> new int[0]);
            if (xyz.length != 3 || xyz[0] < 0 || xyz[0] >= width || xyz[1] < 0 || xyz[1] >= height || xyz[2] < 0 || xyz[2] >= length)
                throw new IOException("Block entity outside room");
            int i = (xyz[1]*length + xyz[2])*width + xyz[0];
            var payload = version == 3 ? record.getCompoundOrEmpty("Data").copy() : record.copy();
            payload.remove("Id");
            payload.remove("Pos");
            payload.putString("id", record.getStringOr("Id", ""));
            var tile = new CompoundTag();
            tile.putInt("index", i);
            tile.put("nbt", payload);
            tileBlocks.add(tile);
        }
        // Vanilla removes retired block entities (including old beds) in their enclosing structure, not in isolation.
        var structure = new CompoundTag();
        structure.put("blocks", tileBlocks);
        var fixedStructure = DataFixTypes.STRUCTURE.updateToCurrentVersion(DataFixers.getDataFixer(), structure, sourceVersion);
        var tiles = new HashMap<Integer, CompoundTag>();
        for (var tag : fixedStructure.getListOrEmpty("blocks")) {
            var tile = tag.asCompound().orElseThrow();
            var dataTag = tile.getCompound("nbt");
            if (dataTag.isEmpty()) continue;
            var payload = dataTag.get();
            int i = tile.getInt("index").orElseThrow();
            var id = Identifier.tryParse(payload.getStringOr("id", ""));
            if (id == null || BuiltInRegistries.BLOCK_ENTITY_TYPE.getOptional(id).filter(t -> t.isValid(states[i])).isEmpty())
                throw new IOException("Unexpected block entity type " + id + " at index " + i);
            if (tiles.put(i, payload) != null) throw new IOException("Duplicate block entity position");
        }
        return new SpongeRoom(states, tiles, width, length);
    }

    private BlockPos rotated(int i, Rotation rotation) {
        var p = pos(i);
        return switch (rotation) {
            case NONE -> p;
            case CLOCKWISE_90 -> new BlockPos(length-1-p.getZ(),p.getY(),p.getX());
            case CLOCKWISE_180 -> new BlockPos(width-1-p.getX(),p.getY(),length-1-p.getZ());
            case COUNTERCLOCKWISE_90 -> new BlockPos(p.getZ(),p.getY(),width-1-p.getX());
        };
    }

    public void place(ServerLevel level, BlockPos tileMin, Rotation rotation) {
        if (level.isOutsideBuildHeight(tileMin) || level.isOutsideBuildHeight(tileMin.above(height()-1)))
            throw new IllegalStateException("房间超出世界建造高度");
        // Preserve the source's multiblock shapes while placing their other halves and attached blocks.
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
        for (int i = 0; i < states.length; i++) {
            var target = tileMin.offset(rotated(i, rotation));
            var state = states[i].rotate(level, target, rotation);
            if (level.getBlockState(target) != state) level.setBlock(target, state, flags);
        }
        for (var entry : blockEntities.entrySet()) {
            var target = tileMin.offset(rotated(entry.getKey(), rotation));
            var blockEntity = level.getBlockEntity(target);
            if (blockEntity == null) throw new dev.endless.ui.UiText.Failure("block_entity",target.toShortString());
            var data = entry.getValue().copy();
            data.putInt("x", target.getX());
            data.putInt("y", target.getY());
            data.putInt("z", target.getZ());
            try (var problems = new ProblemReporter.ScopedCollector(blockEntity.problemPath(), LogUtils.getLogger())) {
                blockEntity.loadWithComponents(TagValueInput.create(problems, level.registryAccess(), data));
            }
            blockEntity.setChanged();
            var state = level.getBlockState(target);
            level.sendBlockUpdated(target, state, state, Block.UPDATE_CLIENTS);
        }
    }
}
