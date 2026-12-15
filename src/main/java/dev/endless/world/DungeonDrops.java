package dev.endless.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.mixin.MobLootSeed;
import dev.endless.player.ArsenalItems;
import dev.endless.player.DataCatalog;
import dev.endless.player.GemSockets;
import dev.endless.player.RolledGear;
import dev.endless.player.RunRelics;
import dev.endless.player.Talents;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

@EventBusSubscriber(modid="endless")
public final class DungeonDrops {
    private record Prize(ItemStack stack,int weight,int minStage) {
        static final Codec<Prize> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.CODEC.fieldOf("stack").forGetter(Prize::stack),
                Codec.intRange(1,1_000_000).optionalFieldOf("weight",1).forGetter(Prize::weight),
                Codec.intRange(1,1000).optionalFieldOf("min_stage",1).forGetter(Prize::minStage)).apply(i,Prize::new));
    }
    private record Pool(double chance,double gemChance,List<Prize> items) {
        static final Codec<Pool> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.doubleRange(0,1).fieldOf("chance").forGetter(Pool::chance),
                Codec.doubleRange(0,1).optionalFieldOf("gem_chance",0.0).forGetter(Pool::gemChance),
                Prize.CODEC.listOf().fieldOf("items").forGetter(Pool::items)).apply(i,Pool::new));
    }
    private static final DataCatalog<Pool,Map<Identifier,Pool>> POOLS =
            new DataCatalog<>("enemy_drops",Pool.CODEC,Map::copyOf);
    private DungeonDrops() {}
    public static List<ItemStack> codexItems(ServerPlayer player) {
        return POOLS.get(player).entrySet().stream().sorted(Map.Entry.comparingByKey())
                .flatMap(pool -> pool.getValue().items.stream()).map(prize -> prize.stack.copy()).toList();
    }
    @SubscribeEvent public static void reload(AddServerReloadListenersEvent event) {POOLS.register(event);}

    private static Encounters.Room encounter(ServerLevel level,Mob mob) {
        var data=mob.getPersistentData();
        if(level.dimension()!=Arena.DIMENSION || !data.contains("endless.enemy")) return null;
        var r=Encounters.of(level).get(data.getIntOr("endless.slot", 0),data.getIntOr("endless.depth", 0));
        int index=data.getIntOr("endless.enemy", 0);
        return r!=null && index>=0 && index<r.size() && r.enemyId(index).equals(mob.getUUID()) ? r : null;
    }

    private static int seat(ServerPlayer p) {
        var run=RunRelics.run(p);
        return run==null ? 0 : run.teamIndex(p.getUUID());
    }
    private static ServerPlayer owner(ServerLevel level,Encounters.Room room,net.minecraft.world.entity.Entity source) {
        if(source instanceof ServerPlayer p && Arena.inRoom(p,room.slot(),room.depth())) return p;
        return level.players().stream().filter(p -> !p.isSpectator() && Arena.inRoom(p,room.slot(),room.depth()))
                .min(Comparator.comparingInt(DungeonDrops::seat)).orElse(null);
    }
    static long seed(Encounters.Room r,int index,int seat,int revivals) {
        long value=r.roomSeed() ^ (0x9e3779b97f4a7c15L*(1L+index)) ^ (0x5bf03635ac48a135L*(1L+seat))
                ^ (0x94d049bb133111ebL*revivals);
        return value==0 ? 1 : value;
    }
    @SubscribeEvent public static void death(LivingDeathEvent event) {
        if(!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) return;
        var r=encounter(level,mob);
        if(r==null) return;
        var p=owner(level,r,event.getSource().getEntity());
        var data=mob.getPersistentData();
        long seed=seed(r,data.getIntOr("endless.enemy", 0),p==null ? 0 : seat(p),data.getIntOr("endless:revivals", 0));
        ((MobLootSeed)mob).endless$setLootSeed(seed);
    }
    static ItemStack equipment(ServerPlayer p,Encounters.Room r,int index,long seed,double talent) {
        var id=Identifier.fromNamespaceAndPath("endless",r.entry(index).spawn().profile());
        var pool=POOLS.get(p).get(id);
        var random=new SplittableRandom(seed^0x16f11fe89b0d677cL);
        if(pool==null || random.nextDouble()>=Math.clamp(pool.chance+talent,0,1)) return ItemStack.EMPTY;
        int stage=Math.max(1,r.data().getIntOr("stage", 0));
        var allowed=pool.items.stream().filter(item -> item.minStage<=stage && ArsenalItems.eligible(p,item.stack)).toList();
        if(allowed.isEmpty()) return ItemStack.EMPTY;
        long pick=random.nextLong(allowed.stream().mapToLong(Prize::weight).sum());
        for(var item:allowed) {
            pick-=item.weight;
            if(pick<0) return RolledGear.roll(p,item.stack.copy(),random,"drop");
        }
        return ItemStack.EMPTY;
    }
    static ItemStack gem(ServerPlayer player, Encounters.Room room, int index, long seed) {
        var profile = Identifier.fromNamespaceAndPath("endless", room.entry(index).spawn().profile());
        var pool = POOLS.get(player).get(profile);
        var random = new SplittableRandom(seed ^ 0x6ce3841a79d1bf25L);
        if (pool == null || random.nextDouble() >= pool.gemChance()) return ItemStack.EMPTY;
        var run = RunRelics.run(player);
        int tier = run == null ? 1 : run.tierAt(room.depth());
        return GemSockets.randomGem(player, random, tier);
    }
    static void handle(ServerLevel level,LivingDropsEvent event) {
        if(!(event.getEntity() instanceof Mob mob)) return;
        var room=encounter(level,mob);
        if(room==null) return;
        var p=owner(level,room,event.getSource().getEntity());
        if(p==null || !level.getGameRules().get(GameRules.MOB_DROPS)) {event.getDrops().clear();return;}
        // Vanilla materials retain their entity loot table. Randomly equipped vanilla gear is replaced by the run's pool.
        event.getDrops().removeIf(drop -> !ArsenalItems.eligible(p,drop.getItem())
                || !RolledGear.codexGroup(p,drop.getItem()).isEmpty() || !ArsenalItems.family(drop.getItem()).isEmpty());
        int index=mob.getPersistentData().getIntOr("endless.enemy", 0);
        long seed = mob.getLootTableSeed();
        for (var stack : List.of(equipment(p, room, index, seed, Talents.lootBonus(p)), gem(p, room, index, seed))) {
            if (stack.isEmpty()) continue;
            var drop = new ItemEntity(level, mob.getX(), mob.getY(), mob.getZ(), stack);
            drop.setDefaultPickUpDelay();
            event.getDrops().add(drop);
        }
    }
}
