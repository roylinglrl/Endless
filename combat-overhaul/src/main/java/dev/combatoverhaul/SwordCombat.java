package dev.combatoverhaul;

import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "combat_overhaul")
public final class SwordCombat {
    public record Stroke(int serial, int slot, int target) implements CustomPacketPayload {
        public static final Type<Stroke> TYPE = new Type<>(Identifier.parse("combat_overhaul:sword_stroke"));
        static final StreamCodec<RegistryFriendlyByteBuf, Stroke> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Stroke::serial, ByteBufCodecs.VAR_INT, Stroke::slot,
                ByteBufCodecs.VAR_INT, Stroke::target, Stroke::new);
        @Override public Type<Stroke> type() { return TYPE; }
    }

    public record Stage(int serial, int stage) implements CustomPacketPayload {
        public static final Type<Stage> TYPE = new Type<>(Identifier.parse("combat_overhaul:sword_stage"));
        static final StreamCodec<RegistryFriendlyByteBuf, Stage> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Stage::serial, ByteBufCodecs.VAR_INT, Stage::stage, Stage::new);
        @Override public Type<Stage> type() { return TYPE; }
    }

    public record Impact(int serial) implements CustomPacketPayload {
        public static final Type<Impact> TYPE = new Type<>(Identifier.parse("combat_overhaul:sword_impact"));
        static final StreamCodec<RegistryFriendlyByteBuf, Impact> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Impact::serial, Impact::new);
        @Override public Type<Impact> type() { return TYPE; }
    }

    private static final class State {
        final SwordChain chain = new SwordChain();
        int serial, stage, due, target = -1;
        boolean continuing, fullBeat;
        Entity striking;
    }
    private static final WeakHashMap<ServerPlayer, State> players = new WeakHashMap<>();

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Stroke.TYPE, Stroke.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) start(player, packet);
        }).playToClient(Stage.TYPE, Stage.CODEC).playToClient(Impact.TYPE, Impact.CODEC);
    }

    private static void start(ServerPlayer player, Stroke request) {
        var state = players.computeIfAbsent(player, ignored -> new State());
        var sword = player.getMainHandItem();
        if (!player.isAlive() || player.isSpectator() || player.isUsingItem() || player.containerMenu != player.inventoryMenu
                || player.getInventory().getSelectedSlot() != request.slot || WeaponFamily.of(sword) != WeaponFamily.SWORD
                || state.due != 0 || (state.chain.holding(player) && player.tickCount + 1 < state.chain.readyTick())
                || player.cannotAttackWithItem(sword, 0)) {
            PacketDistributor.sendToPlayer(player, new Stage(request.serial, 0));
            return;
        }
        state.stage = state.chain.next(player);
        state.continuing = state.chain.holding(player);
        var timing = SwingTiming.of(player);
        state.chain.start(player, state.stage, timing);
        state.due = player.tickCount + timing.contact();
        state.target = request.target;
        state.serial = request.serial;
        PacketDistributor.sendToPlayer(player, new Stage(request.serial, state.stage));
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var state = players.get(player);
        if (state == null) return;
        if (!state.chain.holding(player) || player.isUsingItem()) {
            players.remove(player);
            return;
        }
        if (state.due == 0 || player.tickCount < state.due) return;
        state.due = 0;
        Entity target = state.target < 0 ? null : player.level().getEntityOrPart(state.target);
        try {
            if (target != null && withinStroke(player, target)) {
                // Adjacent integer ticks may straddle a fractional cooldown. Only round up
                // the final tick of a scheduled follow-up, during this primary attack.
                state.fullBeat = state.continuing && player.getAttackStrengthScale(1.5f) >= .99999f;
                state.striking = target;
                player.connection.handleAttack(new ServerboundAttackPacket(target.getId()));
            }
        } finally {
            state.striking = null;
            state.fullBeat = false;
            player.connection.handlePunch(ServerboundPunchPacket.INSTANCE);
        }
    }

    private static boolean withinStroke(ServerPlayer player, Entity target) {
        var bounds = target.getBoundingBox();
        if (target == player || !target.isAlive() || !target.isAttackable()
                || !player.isWithinAttackRange(player.getMainHandItem(), bounds, .25) || !player.hasLineOfSight(target)) return false;
        var eye = player.getEyePosition();
        var contact = bounds.inflate(.30);
        // Range has already been checked using the held item's own range component.
        // Trace far enough to cover the full target, including large and overlapping mobs.
        double distance = eye.distanceTo(bounds.getCenter()) + contact.getSize() * 2 + 1;
        return contact.contains(eye) || contact.clip(eye, eye.add(player.getLookAngle().scale(distance))).isPresent();
    }

    public static boolean finisher(ServerPlayer player, Entity target) {
        var state = players.get(player);
        return state != null && state.stage == 3 && state.striking == target;
    }

    public static void confirmImpact(ServerPlayer player, Entity target) {
        var state = players.get(player);
        if (state != null && state.striking == target)
            PacketDistributor.sendToPlayer(player, new Impact(state.serial));
    }

    public static boolean followUp(ServerPlayer player, Entity target) {
        var state = players.get(player);
        return state != null && state.continuing && state.striking == target;
    }

    public static boolean fullyChargedBeat(ServerPlayer player) {
        var state = players.get(player);
        return state != null && state.striking != null && state.fullBeat;
    }
}
