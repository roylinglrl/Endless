package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.combatoverhaul.client.GrassMelee;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClipContext.class)
abstract class GrassOutlineMixin {
    @Shadow @Final private ClipContext.Block block;
    @Shadow @Final private CollisionContext collisionContext;

    @ModifyReturnValue(method = "getBlockShape", at = @At("RETURN"))
    private VoxelShape endless$omitSoftPlants(VoxelShape outline, BlockState state, BlockGetter level, BlockPos pos) {
        if (block == ClipContext.Block.OUTLINE && GrassMelee.picking()
                && GrassMelee.transparent(state, level, pos, collisionContext)) {
            return Shapes.empty();
        }
        return outline;
    }
}
