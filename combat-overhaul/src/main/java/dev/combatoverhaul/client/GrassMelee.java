package dev.combatoverhaul.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;

public final class GrassMelee {
    private static final ThreadLocal<Boolean> PICKING = new ThreadLocal<>();

    private GrassMelee() {}

    public static boolean picking() { return Boolean.TRUE.equals(PICKING.get()); }

    public static boolean transparent(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var block = state.getBlock();
        return (block instanceof VegetationBlock || block instanceof GrowingPlantBlock || block instanceof VineBlock)
                && state.getCollisionShape(level, pos, context).isEmpty();
    }

    public static HitResult attackTarget(Minecraft game) {
        if (game.player == null || game.level == null || game.gameMode == null
                || game.gameMode.getPlayerMode() != GameType.ADVENTURE
                || !(game.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return game.hitResult;
        }
        var camera = game.getCameraEntity();
        var pos = hit.getBlockPos();
        if (camera == null || !transparent(game.level.getBlockState(pos), game.level, pos, CollisionContext.of(camera))) {
            return hit;
        }
        // Repeat the input tick's vanilla pick, including held-item reach, only with soft plants omitted.
        PICKING.set(true);
        try {
            var target = game.player.raycastHitResult(1.0f, camera);
            return target instanceof EntityHitResult ? target : hit;
        } finally {
            PICKING.remove();
        }
    }
}
