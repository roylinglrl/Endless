package dev.endless;

import dev.endless.player.DungeonCoins;
import dev.endless.player.ExpeditionKit;
import dev.endless.player.RoomRewards;
import dev.endless.run.RunStore.Run;
import dev.endless.ui.Codex;
import dev.endless.world.RewardChest;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

@EventBusSubscriber(modid = "endless")
final class RewardMenu {
    private final EndlessWorld world;

    RewardMenu(EndlessWorld world) { this.world = world; }

    void open(ServerPlayer player, Run run, int depth, BlockPos pos) {
        if (player.containerMenu instanceof PersonalMenu existing && existing.pos.equals(pos)) return;
        boolean firstOpen = !ExpeditionKit.hasReward(player, depth);
        int coins = DungeonCoins.reward(world.store.roomGold(player.getUUID(), depth));
        var contents = RoomRewards.contents(player, run.seed(), depth, "boss", pos, coins);
        var result = player.openMenu(new SimpleMenuProvider((id, inventory, viewer) ->
                new PersonalMenu(id, inventory, player, run, depth, pos, contents), Component.translatable("endless.room.reward")));
        if (result.isEmpty()) return;
        if (firstOpen) RoomRewards.markOpened(player, depth, contents);
        RewardChest.showOpened(player, pos, true);
        player.level().playSound(null, pos, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 0.5F, 1.0F);
    }

    @SubscribeEvent public static void loggingOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.containerMenu instanceof PersonalMenu)
            player.doCloseContainer();
    }

    static void closePersonal(ServerPlayer player) {
        if (player.containerMenu instanceof PersonalMenu) player.closeContainer();
    }

    private final class PersonalMenu extends ChestMenu {
        private final ServerPlayer owner;
        private final Run run;
        private final int depth;
        private final BlockPos pos;
        private final ServerLevel level;
        private final Block block;
        private final RoomRewards.Chest chest;

        PersonalMenu(int id, Inventory inventory, ServerPlayer owner, Run run, int depth, BlockPos pos, RoomRewards.Chest chest) {
            super(MenuType.GENERIC_9x3, id, inventory, chest.slots(), 3);
            this.owner = owner;
            this.run = run;
            this.depth = depth;
            this.pos = pos.immutable();
            this.level = owner.level();
            this.block = level.getBlockState(pos).getBlock();
            this.chest = chest;
            setCarried(chest.cursor());
        }

        @Override public boolean stillValid(Player viewer) {
            var current = world.store.active(viewer.getUUID());
            return viewer == owner && owner.level() == level && owner.isAlive() && !owner.isSpectator()
                    && current != null && current.slot() == run.slot() && current.seed() == run.seed()
                    && level.getBlockState(pos).is(block) && owner.isWithinBlockInteractionRange(pos, 2);
        }

        @Override protected Slot addSlot(Slot slot) {
            if (slot.getSection() != Slot.Section.CONTAINER) return super.addSlot(slot);
            return super.addSlot(new Slot(slot.container, slot.getContainerSlot(), slot.x, slot.y, slot.getSection()) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public void onTake(Player viewer, ItemStack stack) {
                    super.onTake(viewer, stack);
                    if (!stack.isEmpty()) Codex.discoverGear(owner, stack);
                }
            });
        }

        @Override public ItemStack quickMoveStack(Player viewer, int index) {
            if (index < 0 || index >= RoomRewards.CHEST_SIZE) return ItemStack.EMPTY;
            var moved = super.quickMoveStack(viewer, index);
            if (!moved.isEmpty()) Codex.discoverGear(owner, moved);
            return moved;
        }

        @Override public void clicked(int index, int button, ContainerInput input, Player viewer) {
            super.clicked(index, button, input, viewer);
            RoomRewards.snapshot(owner, depth, chest.slots(), getCarried());
        }

        @Override public void removed(Player viewer) {
            // The cursor belongs to this saved menu until the player explicitly moves its stack.
            var cursor = getCarried();
            setCarried(ItemStack.EMPTY);
            super.removed(viewer);
            if (!ExpeditionKit.hasKit(owner)) return;
            RoomRewards.snapshot(owner, depth, chest.slots(), cursor);
            ExpeditionKit.savePlayer(owner);
            if (owner.level() == level && !owner.hasDisconnected()) {
                RewardChest.showOpened(owner, pos, false);
                level.playSound(null, pos, SoundEvents.CHEST_CLOSE, SoundSource.BLOCKS, 0.5F, 1.0F);
            }
            if (run.finalRoom(depth) && !RoomRewards.hasRemainder(owner, depth) && !owner.hasDisconnected()) {
                // The vanilla close handler must finish replacing containerMenu before settlement changes inventory.
                var server = level.getServer();
                server.schedule(new TickTask(server.getTickCount(), () -> {
                    var current = world.store.active(owner.getUUID());
                    if (server.getPlayerList().getPlayer(owner.getUUID()) == owner && current != null
                            && current.slot() == run.slot() && current.seed() == run.seed() && owner.containerMenu == owner.inventoryMenu)
                        world.leave(owner);
                }));
            }
        }
    }
}
