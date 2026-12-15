package dev.endless.world;

import dev.endless.player.ExpeditionKit;

import com.mojang.logging.LogUtils;
import dev.endless.player.RunRelics;
import dev.endless.ui.Codex;
import dev.endless.run.RunStore;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;
import net.neoforged.bus.api.IEventBus;

public final class Arena {
    public static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath("endless", "dungeon"));
    private static final String SLOT = "endless.slot";
    private static final String DEPTH = "endless.depth";
    private static final String INDEX = "endless.enemy";
    private static final ThreadLocal<Mob> FINALIZING = new ThreadLocal<>();
    private static final Logger LOGGER = LogUtils.getLogger();

    private Arena() {}

    public static void register(IEventBus modBus) {
        ForestPathStep.register(modBus);
        GemBench.register(modBus);
        ArcaneBench.register(modBus);
        RewardChest.register(modBus);
        NeoForge.EVENT_BUS.addListener(Arena::tick);
        NeoForge.EVENT_BUS.addListener(Arena::joined);
        NeoForge.EVENT_BUS.addListener(Arena::died);
        NeoForge.EVENT_BUS.addListener(Arena::pickedUp);
        NeoForge.EVENT_BUS.addListener(Arena::removed);
    }

    public static boolean isAvailable(MinecraftServer server) {
        return server.getLevel(DIMENSION) != null;
    }

    private static ServerLevel level(MinecraftServer server) {
        ServerLevel level = server.getLevel(DIMENSION);
        if (level == null) throw new IllegalStateException("Missing dimension endless:dungeon");
        return level;
    }

    public static void camp(ServerPlayer player) {
        Hub.camp(player);
    }

    public static boolean inCamp(ServerPlayer player) {
        return Hub.inCamp(player);
    }

    public static boolean inRoom(ServerPlayer player, int slot, int depth) {
        return depth >= 0 && roomDepth(player,slot) == depth;
    }

    public static int roomDepth(ServerPlayer player, int slot) {
        if (player.level().dimension()!=DIMENSION) return -1;
        var room = Encounters.of(player.level()).at(player.blockPosition());
        return ForestLab.campaign(room) && room.slot()==slot && ForestLab.of(room).contains(player.blockPosition()) ? room.depth() : -1;
    }

    public static int routePad(ServerPlayer player, int slot, int depth) {
        if (!player.isAlive() || player.isSpectator() || !player.level().dimension().equals(DIMENSION)
                || !inRoom(player, slot, depth)) return 0;
        var room = Encounters.of(player.level()).get(slot,depth);
        return ForestLab.of(room).vote(player,room);
    }

    public static void enter(ServerPlayer player, int slot, int depth) {
        var level = level(player.level().getServer());
        var room = Encounters.of(level).get(slot,depth);
        if (!ForestLab.campaign(room)) throw new IllegalStateException("地图尚未生成");
        var forest=ForestLab.of(room);
        RoomLab.teleport(player,level,forest.start(level,room),180,0);
        if (ExpeditionKit.hasReward(player,depth)) RewardChest.showOpened(player,forest.reward(),false);
    }

    public static void prepare(MinecraftServer server, RunStore.Run run) {
        var level = level(server);
        var encounters = Encounters.of(level);
        var existing = encounters.get(run.slot(),run.depth());
        if (ForestLab.campaign(existing)) return;
        if (existing != null) erase(level,encounters,existing);
        long roomSeed = run.seed() ^ (0x9e3779b97f4a7c15L * run.depth());
        int party = Math.clamp(run.members().stream().filter(id -> server.getPlayerList().getPlayer(id)!=null).count(),1,4);
        String theme=run.themeAt(run.depth());
        var plan = RoomSpawns.plan(server,"boss",party,run.stage(),run.difficulty(),theme,roomSeed,run.rule("elites"));
        var room = ForestLab.createStage(level,run.slot(),run.depth(),roomSeed,party,plan,theme);
        var data = room.data();
        data.putString("theme",theme);
        data.putBoolean("boss_rush",run.mode().equals("boss_rush"));
        if (run.cleared()) data.putString("outcome","success");
        data.putInt("stage",run.stage());
        data.putInt("difficulty",run.difficulty());
        data.putBoolean("final",run.finalRoom(run.depth()));
        data.putBoolean("revival",run.rule("rebirth"));
        data.putBoolean("dark",run.rule("darkness"));
        data.putBoolean("elites",run.rule("elites"));
        data.putBoolean("secret_boss",run.finalRoom(run.depth()) && run.difficulty() >= 15);
        encounters.put(room);
    }

    public static String outcome(MinecraftServer server,int slot,int depth) {
        var room = Encounters.of(level(server)).get(slot,depth);
        return room == null ? "pending" : room.outcome();
    }

    public static boolean rewardAllowed(MinecraftServer server,int slot,int depth) {
        return outcome(server,slot,depth).equals("success");
    }

    public static void updateSigns(MinecraftServer server, RunStore.Run run, int depth) {
        var level = level(server);
        var room = Encounters.of(level).get(run.slot(),depth);
        if (ForestLab.campaign(room) && room.cleared()) ForestLab.of(room).finish(level,room,run.signExits(depth));
    }

    public static String station(ServerPlayer player, int slot, int depth, BlockPos clicked) {
        if (!inRoom(player, slot, depth) || !player.isAlive() || player.isSpectator()) return "";
        var room=Encounters.of(player.level()).get(slot,depth);
        if (ForestLab.campaign(room))
            return room.cleared() && ForestLab.of(room).reward().equals(clicked) ? "claim" : "";
        return "";
    }

    public static boolean visitForest(ServerPlayer player,RunStore.Run run,BlockPos pos) {
        var room=Encounters.of(player.level()).get(run.slot(),roomDepth(player,run.slot()));
        if (!ForestLab.campaign(room) || !ForestLab.canUse(player,room)) return false;
        var forest=ForestLab.of(room);
        if (!player.level().getBlockState(pos).is(RewardChest.BLOCK.get())) return forest.visit(player,room,pos);
        forest.open(player,room,pos);
        return true;
    }

    public static void reconcile(MinecraftServer server, Set<Integer> activeSlots) {
        if (!isAvailable(server)) return;
        List<Integer> orphaned = Encounters.of(level(server)).rooms().stream().map(Encounters.Room::slot)
                .distinct().filter(slot -> !activeSlots.contains(slot)).toList();
        for (int slot : orphaned) cleanup(server, slot, 3);
    }

    public static void cleanup(MinecraftServer server, int slot, int maxDepth) {
        ServerLevel level = level(server);
        Encounters encounters = Encounters.of(level);
        int cleared = 0;
        for (Encounters.Room room : List.copyOf(encounters.rooms())) {
            if (room.slot() != slot) continue;
            room.data().putBoolean("retired",true);
            encounters.setDirty();
            if (ForestLab.is(room) || cleared++ < 2) erase(level,encounters,room);
        }
    }

    static void erase(ServerLevel level, Encounters encounters, Encounters.Room room) {
        if (ForestLab.is(room)) {
            ForestLab.retire(level,room);
            return;
        }
        var center = room.center();
        if (DamageRange.TYPE.equals(room.type())) TrainingTargets.remove(level, room);
        encounters.remove(room.slot(),room.depth());
        if (room.woodlandRoute()) WoodlandRoute.clear(level,room);
        else {
            RoomBlocks.clear(level,center,room.radius());
            if (room.data().contains("trail_lane") || ForestTrail.forest(room)) ForestTrail.clear(level,room);
        }
        int reach=room.woodlandRoute()?room.groveStep()/2-1:room.radius()+1;
        for (Entity entity : level.getEntitiesOfClass(Entity.class,new AABB(center).inflate(reach,room.woodlandRoute()?65:RoomBlocks.HEIGHT+8,reach),
                e -> !(e instanceof ServerPlayer))) entity.discard();
    }

    private static boolean encounterLevel(ServerLevel level) {
        return level.dimension().equals(DIMENSION) || level.dimension().equals(RoomLab.DIMENSION);
    }

    private static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !encounterLevel(level)) return;
        var encounters = Encounters.of(level);
        encounters.rooms().stream().filter(room -> room.data().getBooleanOr("retired", false)
                    && (ForestLab.is(room) || level.dimension()==RoomLab.DIMENSION || level.getGameTime()%10==0)).findFirst()
                .ifPresent(room -> {
                    if (ForestLab.is(room)) ForestLab.clean(level,room);
                    else erase(level,encounters,room);
                });
        if (level.players().isEmpty()) return;
        var forests = new java.util.HashSet<Encounters.Room>();
        for (var player : level.players()) {
            var room = encounters.at(player.blockPosition());
            if (ForestLab.campaign(room) && ForestLab.canUse(player,room)) {
                ForestLab.of(room).tick(player,room);
                if (level.getGameTime()%10==0 && forests.add(room)) DungeonCombat.tick(level,room);
            }
        }
    }

    static boolean trySpawn(ServerLevel level, Encounters.Room room, BlockPos center, int index) {
        return trySpawn(level,room,center,index,room.entry(index).spawn());
    }

    static boolean trySpawn(ServerLevel level, Encounters.Room room, BlockPos center, int index, RoomSpawns.Spawn spec) {
        try {
            return spawn(level, room, center, index, spec);
        } catch (RuntimeException failure) {
            LOGGER.error("Error spawning {} in dungeon slot {}, depth {}, entry {}",
                    spec.entity(), room.slot(), room.depth(), index, failure);
            // An external hook may have failed after the entity was successfully added.
            return level.getEntity(room.enemyId(index)) instanceof Mob mob && belongs(mob, room, index);
        }
    }

    static boolean entitiesLoaded(ServerLevel level, BlockPos center, int radius) {
        // Entity storage loads separately from terrain. Wait for every chunk of the room before replacing missing mobs.
        int chunkX = center.getX() >> 4;
        int chunkZ = center.getZ() >> 4;
        for (int x = chunkX - radius; x <= chunkX + radius; x++) {
            for (int z = chunkZ - radius; z <= chunkZ + radius; z++) {
                if (!level.areEntitiesLoaded(ChunkPos.pack(x, z))) return false;
            }
        }
        return true;
    }

    public static int guardBaseHealth(boolean boss, int partySize) {
        return (boss ? 30 : 22) + 4 * partySize;
    }

    private static boolean spawn(ServerLevel level, Encounters.Room room, BlockPos center, int index, RoomSpawns.Spawn spec) {
        boolean wandering = index >= room.size();
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(spec.entity()).orElse(null);
        if (type == null || !type.isEnabled(level.enabledFeatures())
                || !(type.create(level, EntitySpawnReason.EVENT) instanceof Mob mob)) return false;
        mob.snapTo(center,0,0);
        mob.setUUID(room.enemyId(index));
        mob.getRandom().setSeed(room.roomSeed() ^ (0x9e3779b97f4a7c15L * (index+1L)));
        Mob previous = FINALIZING.get();
        FINALIZING.set(mob);
        try {
            EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(mob.blockPosition()), EntitySpawnReason.EVENT, null);
        } finally {
            if (previous == null) FINALIZING.remove();
            else FINALIZING.set(previous);
        }
        // Some initializers attach a jockey. The data pack accounts for each requested mob separately.
        mob.stopRiding();
        mob.ejectPassengers();
        if (mob.isRemoved() || mob.isSpawnCancelled()) return false;
        if (wandering) {
            // Keep the chosen clearance from players and camps. A blocked spot can be retried later.
            if (!level.noCollision(mob, mob.getBoundingBox())) return false;
        } else {
            if (!level.noBlockCollision(mob, mob.getBoundingBox()) && !ForestLab.relocate(level,mob,center)) return false;
            mob.setPersistenceRequired();
        }
        mob.setCanPickUpLoot(false);
        var followRange = mob.getAttribute(Attributes.FOLLOW_RANGE);
        if (followRange != null) followRange.setBaseValue(16);
        boolean boss = spec.profile().equals("boss");
        boolean elite = spec.profile().equals("elite");
        if (boss || elite) {
            mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(guardBaseHealth(boss, room.partySize()));
            mob.setHealth(mob.getMaxHealth());
            if (mob.getMainHandItem().isEmpty() && !(mob instanceof net.minecraft.world.entity.monster.RangedAttackMob))
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(boss ? Items.STONE_AXE : Items.WOODEN_SWORD));
            mob.setDropChance(EquipmentSlot.MAINHAND, 0);
            if (elite) {
                mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.CHAINMAIL_CHESTPLATE));
                mob.setDropChance(EquipmentSlot.CHEST, 0);
            }
        }
        DungeonCombat.configure(level,room,index,mob,boss,elite);
        if (wandering) {
            for (var slot : EquipmentSlot.values()) mob.setDropChance(slot,0);
        }
        CompoundTag tag = data(mob);
        tag.putInt(SLOT, room.slot());
        tag.putInt(DEPTH, room.depth());
        tag.putInt(INDEX, index);
        return level.addFreshEntity(mob);
    }

    private static boolean belongs(Entity entity, Encounters.Room room, int index) {
        CompoundTag tag = data(entity);
        return readIndex(tag, SLOT) == room.slot() && readIndex(tag, DEPTH) == room.depth()
                && readIndex(tag, INDEX) == index;
    }

    private static CompoundTag data(Entity entity) {
        return ((IEntityExtension) entity).getPersistentData();
    }

    private static int readIndex(CompoundTag tag, String key) {
        return tag.getInt(key).isPresent() ? tag.getIntOr(key, 0) : -1;
    }

    private static void joined(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.monster.Vex vex && vex.getOwner()!=null
                && data(vex.getOwner()).contains(INDEX)) {event.setCanceled(true);return;}
        Mob initializing = FINALIZING.get();
        if (initializing != null && event.getEntity() instanceof Mob mob && mob != initializing
                && !event.loadedFromDisk() && event.getLevel() == initializing.level()) {
            event.setCanceled(true);
            return;
        }
        if (!event.loadedFromDisk() || !(event.getEntity() instanceof Mob mob)
                || !(event.getLevel() instanceof ServerLevel level) || !encounterLevel(level)) return;
        CompoundTag tag = data(mob);
        if (ForestLab.staleTrader(level,mob)) {
            event.setCanceled(true);
            return;
        }
        if (!tag.contains(SLOT)) return;
        Encounters.Room room = Encounters.of(level).get(readIndex(tag, SLOT), readIndex(tag, DEPTH));
        int index = readIndex(tag, INDEX);
        if (room == null || !room.accepts(index) || !room.enemyId(index).equals(mob.getUUID())
                || room.data().getBooleanOr("retired",false)) event.setCanceled(true);
    }

    // Death is confirmed by the time drops are collected. The body can remain for another 20 ticks.
    private static void died(LivingDropsEvent event) {
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (data(entity).read("endless:core", net.minecraft.core.UUIDUtil.CODEC).isPresent()) {event.getDrops().clear();return;}
        if (level.getEntity(entity.getUUID()) != entity) return;
        recordDefeat(level, entity);
        if (level.dimension() == DIMENSION) DungeonDrops.handle(level,event);
    }

    private static void pickedUp(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || player.level().dimension() != DIMENSION) return;
        var stack = event.getOriginalStack();
        if (RunRelics.run(player)!=null) Codex.discoverGear(player, stack);
    }

    private static void removed(EntityLeaveLevelEvent event) {
        var reason = event.getEntity().getRemovalReason();
        if (event.getLevel() instanceof ServerLevel level && (reason == Entity.RemovalReason.KILLED
                || (reason == Entity.RemovalReason.DISCARDED && level.getDifficulty() != Difficulty.PEACEFUL))) {
            recordDefeat(level, event.getEntity());
        }
    }

    private static void recordDefeat(ServerLevel level, Entity entity) {
        if (!encounterLevel(level)) return;
        CompoundTag tag = data(entity);
        if (!tag.contains(SLOT)) return;
        Encounters encounters = Encounters.of(level);
        Encounters.Room room = encounters.get(readIndex(tag, SLOT), readIndex(tag, DEPTH));
        int index = readIndex(tag, INDEX);
        if (room != null && room.accepts(index) && room.enemyId(index).equals(entity.getUUID())) {
            if (ForestLab.is(room) && (room.data().getBooleanOr("retired",false)
                    || entity.getRemovalReason()==Entity.RemovalReason.DISCARDED)) return;
            room.roster().update(index, Encounters.State.RESOLVED);
            encounters.setDirty();
            if (ForestLab.is(room) && ForestLab.current(room)) ForestLab.of(room).defeated(level,room,index);
        }
    }
}
