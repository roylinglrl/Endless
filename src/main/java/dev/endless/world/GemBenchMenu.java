package dev.endless.world;

import dev.endless.player.GemSockets;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ArmorSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** The bench owns one item. Socket slots display its contents, never a second inventory of gems. */
public final class GemBenchMenu extends AbstractContainerMenu {
    public static final int GEAR = 0;
    public static final int SOCKET_START = 1;
    private static final int EQUIPMENT = SOCKET_START + GemSockets.MAX_SOCKETS;
    private static final int BAG = EQUIPMENT + 5;
    private static final int HOTBAR = BAG + 27;
    private static final int END = HOTBAR + 9;
    private final Inventory inventory;
    private final ContainerLevelAccess access;
    private final SimpleContainer sockets = new SimpleContainer(GemSockets.MAX_SOCKETS);
    private int socketCount;
    private final SimpleContainer input = new SimpleContainer(1) {
        @Override public void setChanged() {
            super.setChanged();
            var equipment = getItem(0);
            socketCount = GemSockets.count(equipment);
            for (int i = 0; i < GemSockets.MAX_SOCKETS; i++) {
                sockets.setItem(i, i < socketCount
                        ? GemSockets.installed(inventory.player.registryAccess(), equipment, i) : ItemStack.EMPTY);
            }
        }
    };

    public GemBenchMenu(int id, Inventory inventory, ContainerLevelAccess access) {
        super(GemBench.MENU.get(), id);
        this.inventory = inventory;
        this.access = access;
        addSlot(new Slot(input, 0, 36, 31, Slot.Section.INPUT) {
            @Override public boolean mayPlace(ItemStack stack) {
                return GemSockets.isEquipment(stack);
            }
            @Override public int getMaxStackSize() { return 1; }
        }.setBackground(Identifier.withDefaultNamespace("container/slot/sword")));
        for (int i = 0; i < GemSockets.MAX_SOCKETS; i++) {
            addSlot(new Slot(sockets, i, 104 + i * 22, 31, Slot.Section.SECOND_INPUT) {
                @Override public boolean isActive() { return getContainerSlot() < socketCount; }
                @Override public int getMaxStackSize() { return 1; }
                // Only a successful gear mutation can change a socket.
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
            }.setBackground(Identifier.withDefaultNamespace("container/slot/diamond")));
        }
        var owner = inventory.player;
        addSlot(new ArmorSlot(inventory, owner, EquipmentSlot.HEAD, 39, 8, 72, InventoryMenu.EMPTY_ARMOR_SLOT_HELMET));
        addSlot(new ArmorSlot(inventory, owner, EquipmentSlot.CHEST, 38, 26, 72, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE));
        addSlot(new ArmorSlot(inventory, owner, EquipmentSlot.LEGS, 37, 44, 72, InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS));
        addSlot(new ArmorSlot(inventory, owner, EquipmentSlot.FEET, 36, 62, 72, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS));
        addSlot(new Slot(inventory, Inventory.SLOT_OFFHAND, 80, 72, Slot.Section.EQUIPMENT) {
            @Override public void setByPlayer(ItemStack stack, ItemStack previous) {
                owner.onEquipItem(EquipmentSlot.OFFHAND, previous, stack);
                super.setByPlayer(stack, previous);
            }
        }.setBackground(InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD));
        addStandardInventorySlots(inventory, 8, 104);
    }

    public ItemStack gear() { return input.getItem(0); }
    public int socketCount() { return socketCount; }

    @Override
    public boolean stillValid(Player player) {
        return access.evaluate((level, pos) -> player.level() == level && level.getBlockState(pos).is(GemBench.BLOCK.get())
                && player.isAlive() && !player.isSpectator() && player.isWithinBlockInteractionRange(pos, 0), true);
    }

    @Override public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer) clearContainer(player, input);
        sockets.clearContent();
        socketCount = 0;
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != sockets && slot.container != input && super.canTakeItemForPickAll(stack, slot);
    }

    @Override public boolean canDragTo(Slot slot) {
        return slot.container != sockets && super.canDragTo(slot);
    }

    private boolean canEdit(Player player) {
        return player == inventory.player && player.containerMenu == this && stillValid(player);
    }

    @Override public void clicked(int index, int button, ContainerInput action, Player player) {
        if (!canEdit(player)) return;
        if (action == ContainerInput.QUICK_MOVE) {
            // Vanilla repeats a shift-click while the source item matches. Fit just one gem per click.
            if (button == 0 || button == 1) quickMoveStack(player, index);
            return;
        }
        if (index >= SOCKET_START && index < EQUIPMENT) {
            if (!(player instanceof ServerPlayer server) || !getSlot(index).isActive()) return;
            int socket = index - SOCKET_START;
            if (action == ContainerInput.PICKUP && (button == 0 || button == 1)) {
                exchange(server, socket, getCarried(), this::setCarried);
            } else if (action == ContainerInput.SWAP && (button >= 0 && button < 9 || button == Inventory.SLOT_OFFHAND)) {
                exchange(server, socket, inventory.getItem(button), stack -> inventory.setItem(button, stack));
            }
            return;
        }
        super.clicked(index, button, action, player);
    }

    private void exchange(ServerPlayer player, int socket, ItemStack held, java.util.function.Consumer<ItemStack> replace) {
        ItemStack base = gear();
        ItemStack outgoing = ItemStack.EMPTY;
        if (sockets.getItem(socket).isEmpty()) {
            if (held.isEmpty()) return;
        } else {
            var removed = GemSockets.remove(player, base, socket);
            if (removed.isEmpty()) return;
            base = removed.get().gear();
            outgoing = removed.get().gem();
        }
        if (!held.isEmpty()) {
            if (!outgoing.isEmpty() && held.getCount() > 1) return;
            var inserted = GemSockets.insert(player, base, socket, held);
            if (inserted.isEmpty()) return;
            base = inserted.get();
            if (outgoing.isEmpty()) outgoing = held.copyWithCount(held.getCount() - 1);
        }
        // Validation runs on copies. No cursor, inventory or equipment mutation on failure.
        replace.accept(outgoing);
        commit(base);
    }

    private void commit(ItemStack equipment) {
        input.setItem(0, equipment);
        access.execute((level, pos) -> level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, .65f, 1.35f));
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (!(player instanceof ServerPlayer server) || !canEdit(player) || index < 0 || index >= END) return ItemStack.EMPTY;
        Slot source = getSlot(index);
        if (!source.isActive() || !source.hasItem()) return ItemStack.EMPTY;
        if (source.container == sockets) {
            var removal = GemSockets.remove(server, gear(), index - SOCKET_START);
            if (removal.isEmpty()) return ItemStack.EMPTY;
            var gem = removal.get().gem();
            if (!moveItemStackTo(gem.copy(), BAG, END, false)) return ItemStack.EMPTY;
            commit(removal.get().gear());
            return gem;
        }
        if (!source.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack original = source.getItem().copy();
        if (index != GEAR && GemSockets.isGem(server, original)) {
            for (int i = 0; i < socketCount; i++) {
                if (sockets.getItem(i).isEmpty()) {
                    var inserted = GemSockets.insert(server, gear(), i, original);
                    if (inserted.isEmpty()) return ItemStack.EMPTY;
                    source.setByPlayer(original.copyWithCount(original.getCount() - 1));
                    commit(inserted.get());
                    return original;
                }
            }
            return ItemStack.EMPTY;
        }
        ItemStack remaining = original.copy();
        boolean moved;
        if (index != GEAR && gear().isEmpty() && getSlot(GEAR).mayPlace(original)) {
            moved = moveItemStackTo(remaining, GEAR, GEAR+1, false);
        } else if (index < BAG) {
            moved = moveItemStackTo(remaining, BAG, END, false);
        } else if (index < HOTBAR) {
            moved = moveItemStackTo(remaining, HOTBAR, END, false);
        } else {
            moved = moveItemStackTo(remaining, BAG, HOTBAR, false);
        }
        if (!moved) return ItemStack.EMPTY;
        source.setByPlayer(remaining);
        source.onTake(player, remaining);
        return original;
    }
}
