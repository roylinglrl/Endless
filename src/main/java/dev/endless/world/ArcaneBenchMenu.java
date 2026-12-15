package dev.endless.world;

import dev.endless.player.StaffSpells;
import dev.endless.player.StaffSpells.Skill;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public final class ArcaneBenchMenu extends AbstractContainerMenu {
    private final SimpleContainer input = new SimpleContainer(2);
    private final ContainerLevelAccess access;

    public ArcaneBenchMenu(int id, Inventory inventory, ContainerLevelAccess access) {
        super(ArcaneBench.MENU.get(), id);
        this.access = access;
        addSlot(new Slot(input, 0, 22, 26, Slot.Section.INPUT) {
            @Override public boolean mayPlace(ItemStack stack) { return StaffSpells.capacity(stack) > 0; }
            @Override public int getMaxStackSize() { return 1; }
        });
        addSlot(new Slot(input, 1, 66, 26, Slot.Section.SECOND_INPUT) {
            @Override public boolean mayPlace(ItemStack stack) { return StaffSpells.scroll(stack) != null; }
        });
        addStandardInventorySlots(inventory, 8, 119);
    }
    public ItemStack staff() { return input.getItem(0); }
    public ItemStack scroll() { return input.getItem(1); }
    public boolean canWrite() { return StaffSpells.canWrite(staff(), scroll()); }

    @Override public boolean stillValid(Player player) {
        return access.evaluate((level,pos) -> player.level() == level && level.getBlockState(pos).is(ArcaneBench.BLOCK.get())
                && player.isAlive() && !player.isSpectator() && player.isWithinBlockInteractionRange(pos,0), true);
    }

    @Override public boolean clickMenuButton(Player player, int button) {
        if (!(player instanceof ServerPlayer p) || player.containerMenu != this || !stillValid(player)) return false;
        // The button names the spell, not its position, so a double click cannot erase the next slot.
        if (button < 0 || button > Skill.values().length) return false;
        boolean changed = button == 0 ? StaffSpells.write(staff(), scroll())
                : StaffSpells.erase(staff(), Skill.values()[button-1]);
        if (!changed) return false;
        input.setChanged();
        broadcastChanges();
        p.level().playSound(null,p.blockPosition(),SoundEvents.ENCHANTMENT_TABLE_USE,SoundSource.BLOCKS,.6f,button == 0 ? 1.2f : .75f);
        return true;
    }
    @Override public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer) clearContainer(player, input);
    }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        var source = slot.getItem();
        var original = source.copy();
        if (index < 2) {
            if (!moveItemStackTo(source, 2, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            int dest = StaffSpells.capacity(source) > 0 ? 0 : 1;
            if (!getSlot(dest).mayPlace(source) || !moveItemStackTo(source, dest, dest+1, false)) return ItemStack.EMPTY;
        }
        if (source.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, source);
        return original;
    }
}
