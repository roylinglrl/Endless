package dev.endless.world;

import dev.endless.ModAdmin;
import dev.endless.player.RunRelics;
import dev.endless.ui.UiText;
import java.util.List;
import java.util.Set;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = "endless")
public final class RoomLab {
    public static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION, Identifier.parse("endless:room_lab"));
    static final String OWNER = "lab_owner";
    private static final String VISIT = "endless:room_lab_visit";

    private RoomLab() {}

    public static boolean inside(ServerPlayer player) { return player.level().dimension() == DIMENSION; }

    private static CompoundTag persisted(ServerPlayer player) {
        return player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
    }

    private static Encounters.Room ownedRoom(Encounters rooms, CompoundTag visit, ServerPlayer player) {
        var room = rooms.get(visit.getIntOr("slot", -1), visit.getIntOr("depth", 1));
        return room != null && room.data().read(OWNER, UUIDUtil.CODEC).filter(player.getUUID()::equals).isPresent() ? room : null;
    }

    private static Encounters.Room currentRoom(ServerPlayer player) {
        if (!inside(player) || !ModAdmin.enabled(player)) return null;
        var rooms = Encounters.of(player.level());
        var room = ownedRoom(rooms, persisted(player).getCompoundOrEmpty(VISIT), player);
        return rooms.at(player.blockPosition()) == room ? room : null;
    }

    public static boolean ownsCurrentRoom(ServerPlayer player) {
        return currentRoom(player) != null;
    }

    static Encounters.Room damageRange(ServerPlayer player) {
        var room = currentRoom(player);
        return room != null && DamageRange.TYPE.equals(room.type())
                && DamageRange.contains(player.blockPosition().subtract(room.center())) ? room : null;
    }

    public static boolean inDamageRange(ServerPlayer player) {
        return damageRange(player) != null;
    }

    public static void enterDamageRange(ServerPlayer player) {
        var room = damageRange(player);
        if (room != null) arrive(player, player.level(), room);
        else generate(player,false,player.getRandom().nextLong());
    }

    public static void resetDamageRange(ServerPlayer player) {
        if (!ModAdmin.enabled(player)) throw new UiText.Failure("admin_disabled");
        var room = damageRange(player);
        if (room == null) throw new UiText.Failure("lab_no_room");
        TrainingTargets.reset(player.level(), room);
        DamageRangeStats.clear(player.level(), room);
    }

    @SubscribeEvent public static void visitForestNpc(PlayerInteractEvent.EntityInteract e) {
        if(e.getEntity() instanceof ServerPlayer player && e.getHand()==InteractionHand.MAIN_HAND
                && ForestLab.npcInteraction(player,e.getTarget())) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    @SubscribeEvent public static void previewChest(PlayerInteractEvent.RightClickBlock event) {
        var viewer = event.getEntity();
        var pos = event.getPos();
        if (viewer.level().dimension() != DIMENSION) return;
        var state=viewer.level().getBlockState(pos);
        if (!state.is(RewardChest.BLOCK.get())) {
            if (viewer instanceof ServerPlayer player && !player.isSpectator() && player.isAlive()
                    && event.getHand()==InteractionHand.MAIN_HAND) {
                var room=currentRoom(player);
                if (ForestLab.is(room) && ForestLab.current(room) && ForestLab.of(room).visit(player,room,pos)) {
                    event.setCanceled(true);
                    event.setCancellationResult(InteractionResult.SUCCESS);
                }
            }
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(viewer instanceof ServerPlayer player) || event.getHand() != InteractionHand.MAIN_HAND
                || player.isSpectator() || !player.isAlive() || !ownsCurrentRoom(player)) return;
        var rooms = Encounters.of(player.level());
        var room = rooms.at(player.blockPosition());
        if (ForestLab.is(room)) {
            if (ForestLab.current(room)) ForestLab.of(room).open(player,room,pos);
            return;
        }
    }

    public static void forest(ServerPlayer player,long seed) {
        generate(player,true,seed);
    }

    private static void generate(ServerPlayer player,boolean forest,long seed) {
        if (!ModAdmin.enabled(player)) throw new UiText.Failure("admin_disabled");
        if (RunRelics.run(player) != null) throw new UiText.Failure("lab_active_run");
        if (BuildingStudio.inside(player)) BuildingStudio.leave(player);
        var server = player.level().getServer();
        var lab = server.getLevel(DIMENSION);
        if (lab == null) throw new UiText.Failure("lab_unavailable");
        var rooms = Encounters.of(lab);
        var saved = persisted(player);
        var visit = saved.getCompoundOrEmpty(VISIT);
        var previous = ownedRoom(rooms, visit, player);
        int slot = previous == null || ForestLab.is(previous) ? rooms.freeCell() : previous.slot();
        var room = forest ? ForestLab.create(lab,slot,seed,player.getUUID())
                : Encounters.Room.create(slot,0,DamageRange.TYPE,seed,1,List.of());
        room.data().store(OWNER, UUIDUtil.CODEC, player.getUUID());
        room.data().putInt("cell", slot);
        if (!inside(player)) {
            visit = new CompoundTag();
            visit.store("dimension", Level.RESOURCE_KEY_CODEC, player.level().dimension());
            visit.store("position", Vec3.CODEC, player.position());
            visit.putFloat("yaw", player.getYRot());
            visit.putFloat("pitch", player.getXRot());
        } else if (!visit.contains("dimension")) {
            throw new UiText.Failure("lab_no_room");
        }
        visit.putInt("slot", slot);
        visit.putInt("depth", room.depth());
        saved.put(VISIT, visit);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, saved);
        if (ForestLab.is(previous)) player.closeContainer();
        if (previous != null) Arena.erase(lab, rooms, previous);
        try {
            if (forest) {
                rooms.put(room);
                teleport(player,lab,ForestLab.of(room).start(lab,room),180,0);
            } else {
                rooms.put(room);
                DamageRange.build(lab, room);
                arrive(player, lab, room);
                TrainingTargets.ensure(lab, room);
            }
        } catch (RuntimeException error) {
            leave(player);
            throw error;
        }
    }

    private static void arrive(ServerPlayer player, ServerLevel lab, Encounters.Room room) {
        teleport(player,lab,Vec3.atBottomCenterOf(room.center().offset(DamageRange.ENTRANCE)),0,15);
    }

    static void teleport(ServerPlayer player, ServerLevel destination, Vec3 position, float yaw, float pitch) {
        player.stopRiding();
        if (!player.teleportTo(destination, position.x, position.y, position.z, Set.of(), yaw, pitch, true))
            throw new UiText.Failure("lab_travel");
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    public static void leave(ServerPlayer player) {
        var saved = persisted(player);
        var visit = saved.getCompoundOrEmpty(VISIT);
        var server = player.level().getServer();
        if (inside(player)) {
            var destination = visit.read("dimension", Level.RESOURCE_KEY_CODEC).map(server::getLevel);
            var pos = visit.read("position", Vec3.CODEC);
            if (destination.isPresent() && pos.isPresent() && destination.get().dimension() != DIMENSION)
                teleport(player, destination.get(), pos.get(), visit.getFloatOr("yaw", 0), visit.getFloatOr("pitch", 0));
            else Hub.camp(player);
        } else if (visit.isEmpty()) return;
        var lab = server.getLevel(DIMENSION);
        if (lab != null) {
            var rooms = Encounters.of(lab);
            var room = ownedRoom(rooms, visit, player);
            if (room != null) Arena.erase(lab, rooms, room);
        }
        saved.remove(VISIT);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, saved);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount%10!=0 && (!inside(player)
                || !ForestLab.is(Encounters.of(player.level()).at(player.blockPosition())))) return;
        if (!inside(player)) {
            if (persisted(player).contains(VISIT)) leave(player);
            return;
        }
        var room = ownedRoom(Encounters.of(player.level()), persisted(player).getCompoundOrEmpty(VISIT), player);
        if (room == null || !ModAdmin.enabled(player)) {
            leave(player);
            return;
        }
        if (ForestLab.is(room)) {
            if (ForestLab.current(room)) ForestLab.of(room).tick(player,room);
            else leave(player);
            return;
        }
        var offset = player.blockPosition().subtract(room.center());
        if (DamageRange.TYPE.equals(room.type())) {
            if (!DamageRange.contains(offset)) arrive(player, player.level(), room);
            TrainingTargets.ensure(player.level(), room);
            return;
        }
        leave(player);
    }

    @SubscribeEvent public static void protectVisitor(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && inside(player)) event.setCanceled(true);
    }

    @SubscribeEvent public static void drops(LivingDropsEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.level().dimension() == DIMENSION) event.getDrops().clear();
    }

    @SubscribeEvent public static void experience(LivingExperienceDropEvent event) {
        if (event.getEntity().level().dimension() == DIMENSION) event.setCanceled(true);
    }
}
