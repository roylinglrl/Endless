package dev.endless.world;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestLidController;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The block has no shared inventory. Its colour and lid are projected to each viewer. */
public final class RewardChest extends BaseEntityBlock {
    public static final Identifier ID = Identifier.parse("endless:reward_chest");
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("endless");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "endless");
    static final DeferredBlock<RewardChest> BLOCK = BLOCKS.registerBlock(ID.getPath(), RewardChest::new,
            p -> p.strength(-1, 3600000).sound(BlockSoundSets.METAL).noOcclusion().noLootTable());
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Display>> DISPLAY = ENTITIES.register(
            ID.getPath(), () -> new BlockEntityType<>(Display::new, Set.of(BLOCK.get())));
    private static final VoxelShape SHAPE = Block.column(14, 0, 14);
    private static final int PERSONAL_OPENED = 1;
    private static final int PERSONAL_RESET = 2;
    private static final int FOREST_LOCK = 3;

    private RewardChest(Properties properties) { super(properties); }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        NeoForge.EVENT_BUS.addListener(RewardChest::chunkSent);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return InteractionResult.SUCCESS;
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Display(pos, state); }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() ? createTickerHelper(type, DISPLAY.get(), (world, pos, block, display) -> display.lid.tickLid()) : null;
    }

    public static void showOpened(ServerPlayer player, BlockPos pos, boolean lidRaised) {
        player.connection.send(new ClientboundBlockEventPacket(pos, BLOCK.get(), PERSONAL_OPENED, lidRaised ? 1 : 0));
    }

    static void resetPreview(ServerPlayer player, BlockPos pos) {
        player.connection.send(new ClientboundBlockEventPacket(pos, BLOCK.get(), PERSONAL_RESET, 0));
    }

    static void locked(ServerPlayer player,BlockPos pos,boolean locked) {
        player.connection.send(new ClientboundBlockEventPacket(pos,BLOCK.get(),FOREST_LOCK,locked?1:0));
    }

    private static void chunkSent(ChunkWatchEvent.Sent event) {
        var level = event.getLevel();
        var player = event.getPlayer();
        if (level.dimension() != Arena.DIMENSION && level.dimension() != RoomLab.DIMENSION) return;
        ChunkPos chunk = event.getPos();
        var room = Encounters.of(level).at(new BlockPos(chunk.x() << 4, 0, chunk.z() << 4));
        if (room == null) return;
        if (ForestLab.is(room)) {
            if (ForestLab.current(room) && !room.data().getBooleanOr("retired",false)) ForestLab.of(room).sync(player,room,chunk);
            return;
        }
    }

    public static final class Display extends BlockEntity {
        private final ChestLidController lid = new ChestLidController();
        private boolean opened;
        private boolean locked;
        public boolean locked() { return locked; }

        private Display(BlockPos pos, BlockState state) { super(DISPLAY.get(), pos, state); }
        public boolean opened() { return opened; }
        public float openness(float partialTick) { return lid.getOpenness(partialTick); }

        @Override public boolean triggerEvent(int event, int data) {
            if (event==FOREST_LOCK) {
                locked=data!=0;
                return true;
            }
            if (event != PERSONAL_OPENED && event != PERSONAL_RESET) return super.triggerEvent(event, data);
            locked=false;
            opened = event == PERSONAL_OPENED;
            lid.shouldBeOpen(opened && data != 0);
            return true;
        }
    }
}
