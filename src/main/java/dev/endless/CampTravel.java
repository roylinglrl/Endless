package dev.endless;

import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;

/** A camp visit can span several adventures. Keep the outside return point until the visit ends. */
public final class CampTravel {
    private static final String KEY = "endless_camp_return";

    public static boolean hasOrigin(ServerPlayer player) {
        return player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompound(KEY).isPresent();
    }

    public static void remember(ServerPlayer player) {
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (data.contains(KEY)) return;
        var origin = new CompoundTag();
        origin.putString("dimension", player.level().dimension().identifier().toString());
        origin.putString("mode", player.gameMode.getGameModeForPlayer().getName());
        origin.putDouble("x", player.getX());
        origin.putDouble("y", player.getY());
        origin.putDouble("z", player.getZ());
        origin.putFloat("yaw", player.getYRot());
        origin.putFloat("pitch", player.getXRot());
        data.put(KEY, origin);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }

    static void home(ServerPlayer player) {
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (data.getCompound(KEY).isEmpty()) throw new IllegalStateException("没有营地往返记录");
        var origin = data.getCompoundOrEmpty(KEY);
        var id = Identifier.tryParse(origin.getStringOr("dimension", ""));
        if (id == null) throw new IllegalStateException("返回维度记录无效");
        var key = ResourceKey.create(Registries.DIMENSION, id);
        var destination = player.level().getServer().getLevel(key);
        if (destination == null) throw new IllegalStateException("出发维度当前不可用");
        if (!player.teleportTo(destination, origin.getDoubleOr("x", 0.0), origin.getDoubleOr("y", 0.0),
                origin.getDoubleOr("z", 0.0), Set.of(), origin.getFloatOr("yaw", 0.0f), origin.getFloatOr("pitch", 0.0f), true)) {
            throw new IllegalStateException("返回出发点失败");
        }
        player.resetFallDistance();
        player.setGameMode(GameType.byName(origin.getStringOr("mode", ""), GameType.SURVIVAL));
        data.remove(KEY);
    }
}
