package dev.endless.player;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Kept in the same player save as the creative inventory, including across disconnects. */
public final class StudioVisit {
    private static final String KEY="endless:studio_visit";
    private static CompoundTag data(ServerPlayer player) {
        return player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
    }
    public static CompoundTag visit(ServerPlayer player) { return data(player).getCompoundOrEmpty(KEY); }

    public static void start(ServerPlayer player) {
        if(!visit(player).isEmpty()) throw new IllegalStateException("Existing studio visit");
        if(player.containerMenu!=player.inventoryMenu) player.closeContainer();
        var inventory=player.getInventory();
        var grid=player.inventoryMenu.getCraftSlots();
        var items=new ListTag();
        for(int i=0;i<inventory.getContainerSize();i++) items.add(SavedStacks.save(player,inventory.getItem(i)));
        for(int i=0;i<grid.getContainerSize();i++) items.add(SavedStacks.save(player,grid.getItem(i)));
        items.add(SavedStacks.save(player,player.inventoryMenu.getCarried()));
        var visit=new CompoundTag();
        visit.put("items",items);
        visit.putInt("selected",inventory.getSelectedSlot());
        visit.store("dimension",Level.RESOURCE_KEY_CODEC,player.level().dimension());
        visit.store("position",Vec3.CODEC,player.position());
        visit.putFloat("yaw",player.getYRot());
        visit.putFloat("pitch",player.getXRot());
        visit.putString("mode",player.gameMode().getName());
        visit.putBoolean("flying",player.getAbilities().flying);
        var data=data(player);
        data.put(KEY,visit);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,data);
        grid.clearContent();
        player.inventoryMenu.getResultSlot().set(ItemStack.EMPTY);
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        inventory.clearContent();
        select(player,0);
    }

    public static void restore(ServerPlayer player) {
        var visit=visit(player);
        if(visit.isEmpty()) return;
        var items=visit.getListOrEmpty("items").stream().map(t->SavedStacks.readStrict(player,t)).toList();
        var inventory=player.getInventory();
        var grid=player.inventoryMenu.getCraftSlots();
        int n=inventory.getContainerSize();
        if(items.size()!=n+grid.getContainerSize()+1) throw new IllegalStateException("Invalid studio inventory");
        if(player.containerMenu!=player.inventoryMenu) player.closeContainer();
        player.setGameMode(GameType.byName(visit.getStringOr("mode","survival")));
        player.getAbilities().flying=player.getAbilities().mayfly && visit.getBooleanOr("flying",false);
        player.onUpdateAbilities();
        for(int i=0;i<n;i++) inventory.setItem(i,items.get(i));
        for(int i=0;i<grid.getContainerSize();i++) grid.setItem(i,items.get(n+i));
        player.inventoryMenu.setCarried(items.getLast());
        select(player,visit.getIntOr("selected",0));
        data(player).remove(KEY);
    }

    private static void select(ServerPlayer player,int slot) {
        player.getInventory().setSelectedSlot(slot);
        player.connection.send(new ClientboundSetHeldSlotPacket(slot));
        player.getInventory().setChanged();
        player.inventoryMenu.slotsChanged(player.inventoryMenu.getCraftSlots());
        player.inventoryMenu.broadcastFullState();
    }
}
