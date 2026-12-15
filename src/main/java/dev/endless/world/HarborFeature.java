package dev.endless.world;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.MapCodec;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** The ocean is part of the base generator. Continue the mainland in every chunk north of the shore. */
@EventBusSubscriber(modid = "endless")
public record HarborFeature() implements Feature {
    private static final MapCodec<HarborFeature> CODEC = MapCodec.unit(HarborFeature::new);

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.FEATURE_TYPE, Identifier.fromNamespaceAndPath("endless", "harbor"), () -> CODEC);
    }

    @Override public MapCodec<HarborFeature> codec() { return CODEC; }

    // Keep only the small shared palette. The number of explored chunks is unbounded.
    private static final Map<String,BlockState> PALETTE=new ConcurrentHashMap<>();

    private static BlockState parse(String key) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, key, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("Invalid harbor block " + key,e);
        }
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        int x0=origin.getX(), z0=origin.getZ();
        if (z0>=HarborTerrain.OPEN_SEA) return false;
        var terrain=new HarborTerrain(x0,z0,16);
        var pos = new BlockPos.MutableBlockPos();
        boolean changed=false;
        for (int x=x0;x<x0+16;x++) {
            for (int z=z0;z<z0+16;z++) {
                var col = terrain.column(x,z);
                if (col==null) continue;
                for (int y=0;y<col.length;y++) if (col[y]!=null) {
                    pos.set(x,HarborTerrain.BASE+HarborTerrain.LOW+y,z);
                    var state=PALETTE.computeIfAbsent(col[y],HarborFeature::parse);
                    changed |= level.setBlock(pos,state,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        return changed;
    }
}
