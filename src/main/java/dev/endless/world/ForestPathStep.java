package dev.endless.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

final class ForestPathStep extends Block {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("endless");
    static final DeferredBlock<ForestPathStep> BLOCK=BLOCKS.registerBlock("forest_path_step",ForestPathStep::new,
            properties->properties.strength(.65f).sound(BlockSoundSets.GRASS));
    // A vanilla dirt path is 15/16 high. This surface sits exactly half a block below it.
    private static final VoxelShape SHAPE=Block.column(16,0,7);

    private ForestPathStep(Properties properties){super(properties);}
    static void register(IEventBus bus){BLOCKS.register(bus);}

    @Override
    protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){
        return SHAPE;
    }
}
