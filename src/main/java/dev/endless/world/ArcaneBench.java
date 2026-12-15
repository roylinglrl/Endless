package dev.endless.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ArcaneBench extends Block {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("endless");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("endless");
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, "endless");
    public static final DeferredBlock<ArcaneBench> BLOCK = BLOCKS.registerBlock("arcane_bench", ArcaneBench::new,
            properties -> properties.strength(2.5f).sound(BlockSoundSets.WOOD));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK);
    public static final DeferredHolder<MenuType<?>, MenuType<ArcaneBenchMenu>> MENU = MENUS.register("arcane_bench",
            () -> IMenuTypeExtension.create((id, inventory, data) -> new ArcaneBenchMenu(id, inventory, ContainerLevelAccess.NULL)));

    private ArcaneBench(Properties properties) { super(properties); }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        MENUS.register(bus);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide() && !player.isSpectator()) player.openMenu(state.getMenuProvider(level, pos));
        return InteractionResult.SUCCESS;
    }

    @Override
    protected MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos) {
        return new SimpleMenuProvider((id, inventory, player) ->
                new ArcaneBenchMenu(id, inventory, ContainerLevelAccess.create(level, pos)), Component.translatable("block.endless.arcane_bench"));
    }
}
