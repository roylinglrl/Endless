package dev.endless.world;

import dev.endless.ui.UiText;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class DamageRangeStats {
    private static final String LAST = "last_damage";
    private static final String TOTAL = "total_damage";

    private DamageRangeStats() {}

    static void record(ServerLevel level, Encounters.Room room, double amount) {
        if (!Double.isFinite(amount) || amount <= 0) return;
        var data = room.data();
        data.putDouble(LAST, amount);
        data.putDouble(TOTAL, data.getDoubleOr(TOTAL, 0) + amount);
        Encounters.of(level).setDirty();
    }

    static void clear(ServerLevel level, Encounters.Room room) {
        room.data().remove(LAST);
        room.data().remove(TOTAL);
        Encounters.of(level).setDirty();
    }

    public static Component summary(ServerPlayer player) {
        var room = RoomLab.damageRange(player);
        if (room == null) throw new UiText.Failure("lab_no_room");
        var data = room.data();
        return Component.translatable("endless.admin.last_damage", format(data.getDoubleOr(LAST, 0)))
                .append("\n").append(Component.translatable("endless.admin.total_damage", format(data.getDoubleOr(TOTAL, 0))));
    }

    private static String format(double value) {
        if (value > 0 && value < 0.01) return "<0.01";
        return new DecimalFormat(value >= 100_000_000 ? "0.##E0" : "0.##",
                DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
    }
}
