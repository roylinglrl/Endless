package dev.endless.player;

import dev.endless.run.RunStore;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

@EventBusSubscriber(modid = "endless")
public final class Mana {
    public static final int MAX = 10;
    static final int REGEN_TICKS = 100;
    private static final String SLOTS = "mana_slots";
    private static final String TICK = "mana_tick";

    // The spellbook is authoritative. Only the owner's HUD needs the current whole slots.
    private static final DeferredRegister<AttachmentType<?>> DATA =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, "endless");
    public static final Supplier<AttachmentType<Integer>> DISPLAY = DATA.register("mana_display",
            () -> AttachmentType.builder(() -> -1)
                    .sync((owner, viewer) -> owner == viewer, ByteBufCodecs.VAR_INT).build());

    private Mana() {}
    public static final Supplier<AttachmentType<Integer>> TARGET = display("spell_target");
    public static final Supplier<AttachmentType<Long>> READY = DATA.register("spell_ready",
            () -> AttachmentType.builder(() -> 0L)
                    .sync((owner, viewer) -> owner == viewer, ByteBufCodecs.VAR_LONG).build());

    private static Supplier<AttachmentType<Integer>> display(String key) {
        return DATA.register(key, () -> AttachmentType.builder(() -> 0)
                .sync((owner, viewer) -> owner == viewer, ByteBufCodecs.VAR_INT).build());
    }
    static void register(IEventBus bus) {
        DATA.register(bus);
        SpellCasting.register(bus);
    }

    static int available(CompoundTag book, long now) {
        if (book.contains("mana")) {
            // Account for elapsed time once using the old 100-point scale.
            double old = book.getDoubleOr("mana", 100d) + Math.max(0L, now - book.getLongOr(TICK, now)) * .12;
            book.putInt(SLOTS, Math.clamp((int)(old / 10), 0, MAX));
            book.remove("mana");
            book.putLong(TICK, now);
        }
        int slots = Math.clamp(book.getIntOr(SLOTS, MAX), 0, MAX);
        if (slots == MAX) return MAX;
        long start = book.getLongOr(TICK, now);
        if (!book.contains(TICK) || start > now) {
            book.putLong(TICK, now);
            return slots;
        }
        int gained = (int)Math.min(MAX - slots, (now - start) / REGEN_TICKS);
        if (gained > 0) {
            slots += gained;
            book.putInt(SLOTS, slots);
            book.putLong(TICK, start + (long)gained * REGEN_TICKS);
        }
        return slots;
    }

    static int cost(RunStore.Run run, int baseCost) {
        return run != null && run.rule("taboo") ? baseCost * 2 : baseCost;
    }

    static boolean cast(ServerPlayer player, RunStore.Run run, CompoundTag book, int baseCost, BooleanSupplier effect) {
        int cost = cost(run, baseCost);
        long now = player.level().getGameTime();
        int slots = available(book, now);
        if (slots < cost || !effect.getAsBoolean()) return false;
        if (cost > 0) {
            // Start the timer only when leaving full mana. Further casts keep the partial interval.
            if (slots == MAX) book.putLong(TICK, now);
            book.putInt(SLOTS, slots - cost);
            sync(player, slots - cost);
        }
        return true;
    }

    private static void sync(ServerPlayer player, int slots) {
        if (player.getData(DISPLAY) != slots) player.setData(DISPLAY, slots);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        boolean expedition = ExpeditionKit.hasKit(player);
        boolean equipped = SpellCasting.tick(player);
        if (!expedition && !equipped) {
            if (player.hasData(DISPLAY)) sync(player, -1);
            return;
        }
        var book = Arcana.spellState(player, !expedition);
        sync(player, available(book, player.level().getGameTime()));
    }
}
