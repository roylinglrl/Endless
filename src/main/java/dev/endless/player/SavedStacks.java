package dev.endless.player;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.ItemStack;

/** Version private item snapshots so vanilla's component upgrades can also run outside normal player inventory. */
public final class SavedStacks {
    private static final int LEGACY_VERSION = 3955;
    private static final String VERSION = "endless:data_version";

    private SavedStacks() {}

    public static CompoundTag save(ServerPlayer player, ItemStack stack) {
        var encoded = (CompoundTag) ItemStack.OPTIONAL_CODEC.encodeStart(
                player.registryAccess().createSerializationContext(NbtOps.INSTANCE),stack).getOrThrow();
        if (!stack.isEmpty()) encoded.putInt(VERSION,SharedConstants.getCurrentVersion().dataVersion().version());
        return encoded;
    }

    static ItemStack readStrict(ServerPlayer player, Tag encoded) {
        return LegacyRewardItems.upgrade(player, decodeStrict(player.registryAccess(), encoded));
    }

    private static ItemStack decodeStrict(HolderLookup.Provider registries, Tag encoded) {
        if (!(encoded instanceof CompoundTag data)) throw new IllegalStateException("Malformed saved item");
        if (data.isEmpty()) return ItemStack.EMPTY;
        int current = SharedConstants.getCurrentVersion().dataVersion().version();
        int version = data.getIntOr(VERSION,LEGACY_VERSION);
        var copy = data.copy();
        copy.remove(VERSION);
        Tag upgraded = copy;
        if (version < current) {
            upgraded = DataFixers.getDataFixer().update(References.ITEM_STACK,new Dynamic<>(NbtOps.INSTANCE,copy),version,current).getValue();
        }
        return ItemStack.CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE),upgraded).getOrThrow();
    }

    public static ItemStack read(ServerPlayer player, Tag encoded) {
        return LegacyRewardItems.upgrade(player, decode(player, encoded));
    }

    static ItemStack decode(ServerPlayer player, Tag encoded) {
        return decode(player.registryAccess(), encoded);
    }

    static ItemStack decode(HolderLookup.Provider registries, Tag encoded) {
        if (!(encoded instanceof CompoundTag tag) || tag.isEmpty()) return ItemStack.EMPTY;
        try {
            return decodeStrict(registries,tag);
        } catch (RuntimeException invalid) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not decode a saved Endless item",invalid);
            return ItemStack.EMPTY;
        }
    }
}
