package dev.endless.world;

import dev.endless.player.DungeonCoins;
import dev.endless.player.ShopStock;
import dev.endless.player.ArsenalItems;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import dev.endless.player.RoomRewards;
import dev.endless.player.SavedStacks;
import dev.endless.ui.ForestMapSync;
import dev.endless.player.RunRelics;
import dev.endless.player.ExpeditionKit;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import static dev.endless.world.ForestMap.*;

/** Streamed forest and Snow Realm encounters, shared by preview and campaign runs. */
final class ForestLab {
    static final String TYPE="forest_map";
    private static final int SIDE=SIZE/16, LAYER=SIZE*SIZE;
    private static final int FLAGS=Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final String BUILT="forest_chunks", BORDER="forest_border_chunks";
    private static final BlockState BARRIER=Blocks.BARRIER.defaultBlockState();
    private static final BlockState WATER_BARRIER=BARRIER.setValue(net.minecraft.world.level.block.BarrierBlock.WATERLOGGED,true);
    private static final WeakHashMap<UUID,ForestLab> CACHE=new WeakHashMap<>();
    private final ForestMap map;
    private final Point merchant;
    private final int bench;
    private boolean checkBench;
    private final byte[] legacyTerrain;
    private final ForestLayout layout;
    private final MineLayout mineLayout;
    private final int[] chunk;
    private final List<Integer> secrets;
    private final java.util.Set<Integer> backfill=new java.util.HashSet<>();
    private static final class Viewer {
        final BitSet seen=new BitSet();
        BitSet completed=new BitSet();
    }
    private final WeakHashMap<ServerPlayer,Viewer> viewers=new WeakHashMap<>();
    private final Map<Integer,Camp> campsByCenter=new HashMap<>();
    private final Map<Integer,Long> revealUntil=new HashMap<>();
    private final Map<Mob,Integer> lastGuardTarget=new WeakHashMap<>();
    private long nextWanderer=-1;
    private ForestChart chart;
    private final BlockState[] palette;
    private final BlockPos origin;
    private final byte[] built;
    private final byte[] borderBuilt;
    private ForestBoundary boundary;

    static boolean is(Encounters.Room room) {
        return room!=null && (TYPE.equals(room.type()) || campaign(room));
    }

    static boolean campaign(Encounters.Room room) {
        return room!=null && room.data().getBooleanOr("forest_campaign",false);
    }

    static boolean canUse(ServerPlayer player,Encounters.Room room) {
        if(!player.isAlive() || player.isSpectator() || room.data().getBooleanOr("retired",false)) return false;
        if(!campaign(room)) return RoomLab.ownsCurrentRoom(player);
        var run=RunRelics.run(player);
        return run!=null && run.slot()==room.slot() && !run.down().contains(player.getUUID())
                && run.visited(room.depth()) && Arena.inRoom(player,room.slot(),room.depth());
    }

    static Encounters.Room create(ServerLevel level,int slot,long seed,UUID owner) {
        return create(level,slot,0,seed,owner,1,List.of(),"forest");
    }

    static Encounters.Room createStage(ServerLevel level,int slot,int depth,long seed,int party,List<RoomSpawns.Spawn> finale,String theme) {
        return create(level,slot,depth,seed,null,party,finale,theme);
    }

    private static Encounters.Room create(ServerLevel level,int slot,int depth,long seed,UUID owner,int party,List<RoomSpawns.Spawn> finale,String theme) {
        boolean snowMirror="snow_mirror".equals(theme),mine="deep_mine".equals(theme);
        boolean cursed="cursed_forest".equals(theme);
        var library=ForestTemplates.stage(level,theme);
        var map=mine?ForestMap.mine(seed,MinePlan.VERSION,library):new ForestMap(seed,PLAN,library,snowMirror);
        var guards=map.camps.stream().flatMap(c->c.guards().stream())
                .map(g->new RoomSpawns.Spawn(Identifier.parse(g.species().entity),"normal")).toList();
        var roster=new ArrayList<>(guards);
        boolean campaign=owner==null;
        if(campaign) {
            for(var spawn:finale) {
                if(cursed && spawn.profile().equals("boss"))
                    spawn=new RoomSpawns.Spawn(Identifier.withDefaultNamespace("wither_skeleton"),"boss");
                roster.add(spawn);
            }
            if(finale.stream().noneMatch(s->s.profile().equals("boss")))
                roster.add(new RoomSpawns.Spawn(Identifier.withDefaultNamespace(cursed?"wither_skeleton":"vindicator"),"boss"));
        }
        var room=Encounters.Room.create(slot,depth,campaign?"boss":TYPE,seed,party,roster);
        if(campaign) {
            room.data().putBoolean("forest_campaign",true);
            room.data().putInt("boss_index",guards.size());
            room.data().putString("outcome","pending");
        } else room.data().store(RoomLab.OWNER,net.minecraft.core.UUIDUtil.CODEC,owner);
        room.data().putInt("cell",campaign?Encounters.of(level).freeCell():slot);
        if(cursed) room.data().putBoolean("cursed_forest",true);
        if(snowMirror) room.data().putBoolean("snow_mirror",true);
        room.data().putInt("forest_size",SIZE);
        room.data().putInt("forest_plan",PLAN);
        if(mine) {
            room.data().putBoolean("deep_mine",true);
            room.data().putInt("mine_plan",MinePlan.VERSION);
        }
        room.data().putByteArray("forest_library",library.encode());
        CACHE.put(room.generation(),new ForestLab(room,map));
        return room;
    }

    private static BlockPos base(Encounters.Room room) {
        int offset=-room.data().getIntOr("forest_size",512)/2-8;
        return room.center().offset(offset,0,offset);
    }

    static boolean current(Encounters.Room room) {
        return room.data().getIntOr("forest_size",512)==SIZE;
    }

    static ForestLab of(Encounters.Room room) {
        return CACHE.computeIfAbsent(room.generation(),id->{
            if(room.data().getBooleanOr("deep_mine",false))
                return new ForestLab(room,ForestMap.mine(room.seed(),room.data().getIntOr("mine_plan",1),
                        room.data().getByteArray("forest_library").map(ForestLibrary::decode).orElse(null)));
            int plan=room.data().getIntOr("forest_plan",1);
            var library=plan<5?null:ForestLibrary.decode(room.data().getByteArray("forest_library").orElseThrow());
            return new ForestLab(room,new ForestMap(room.seed(),plan,library,room.data().getBooleanOr("snow_mirror",false)));
        });
    }

    private ForestLab(Encounters.Room room,ForestMap map) {
        this.map=map;
        for(var camp:map.camps) campsByCenter.put(camp.center(),camp);
        merchant=map.interests.stream().filter(pt->pt.kind()==Kind.TRADER).findFirst().orElseThrow();
        bench=map.interests.stream().filter(pt->pt.kind()==Kind.REST)
                .mapToInt(pt->index(x(pt.pos())+2,z(pt.pos())-2)).findFirst().orElse(-1);
        origin=base(room);
        mineLayout=map.mine==null?null:new MineLayout(map.mine);
        palette=mineLayout!=null && map.library==null?ForestTemplates.palette(MineLayout.materials()):ForestTemplates.palette(map.library);
        if(map.snowMirror) ForestTemplates.winterize(palette,map.library.nativeExtra,map.winter!=null);
        if(mineLayout!=null) {
            layout=null;
            legacyTerrain=null;
            chunk=new int[MinePlan.HEIGHT*256];
            secrets=List.copyOf(map.mine.secrets);
        } else if(map.library!=null) {
            layout=new ForestLayout(map);
            legacyTerrain=null;
            chunk=new int[layout.height*256];
            secrets=layout.secrets;
        } else {
            var generated=ForestBlocks.generate(map);
            legacyTerrain=generated.blocks();
            secrets=generated.secrets();
            layout=null;
            chunk=new int[legacyTerrain.length/LAYER*256];
        }
        borderBuilt=room.data().getByteArray(BORDER).orElseGet(()->new byte[ForestBoundary.SIDE*ForestBoundary.SIDE]);
        built=room.data().getByteArray(BUILT).orElseGet(()->new byte[SIDE*SIDE]);
        checkBench=bench>=0 && built[tile(bench)]!=0;
        if(room.data().getIntOr("forest_plan",1)<3) {
            for(int p:secrets) if(built[tile(p)]!=0 && !room.data().contains(key(p))) backfill.add(p);
        }
        room.data().putInt("forest_height",chunk.length/256);
    }

    private BlockPos feet(int p) { return origin.offset(x(p),map.walkHeight(p)+1,z(p)); }
    private BlockPos loot(Point pt,int p) { return feet(p).above(pt.feature().lootHeight()-1); }
    private int tile(int p) { return x(p)/16+z(p)/16*SIDE; }
    private int local(BlockPos pos) {
        int x=pos.getX()-origin.getX(), z=pos.getZ()-origin.getZ();
        return x<0 || z<0 || x>=SIZE || z>=SIZE?-1:index(x,z);
    }

    boolean contains(BlockPos pos) {
        int y=pos.getY()-origin.getY();
        return local(pos)>=0 && y>=-4 && y<=chunk.length/256+16;
    }

    private int boss() { return index(map.boss().x(),map.boss().z()); }
    BlockPos reward() { return feet(boss()).south(2); }
    private BlockPos pad(int choice) { return feet(boss()).offset(choice==1?-4:4,-1,-4); }

    int vote(ServerPlayer player,Encounters.Room room) {
        if(!room.cleared() || !player.onGround()) return 0;
        for(int i=1;i<=room.data().getIntOr("forest_exits",0);i++) {
            var delta=player.blockPosition().subtract(pad(i).above());
            if(delta.getY()==0 && Math.abs(delta.getX())<=1 && Math.abs(delta.getZ())<=1) return i;
        }
        return 0;
    }

    void finish(ServerLevel level,Encounters.Room room,List<String> exits) {
        clearWanderers(level,room);
        var chest=reward();
        build(level,room,tile(local(chest)));
        if(!level.getBlockState(chest).is(RewardChest.BLOCK.get()))
            level.setBlock(chest,RewardChest.BLOCK.get().defaultBlockState(),FLAGS);
        for(int i=1;i<=exits.size();i++) {
            var pad=pad(i);
            for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++) {
                var pos=pad.offset(x,0,z);
                build(level,room,tile(local(pos)));
                level.setBlock(pos,(exits.get(i-1).isEmpty() ? Blocks.STONE_BRICKS : RoomBlocks.padBlock(i)).defaultBlockState(),FLAGS);
                for(int y=1;y<=3;y++) level.setBlock(pos.above(y),Blocks.AIR.defaultBlockState(),FLAGS);
            }
            GateCaption.update(level,room,i,pad.above(3),exits.get(i-1));
        }
        room.data().putInt("forest_exits",exits.size());
        Encounters.of(level).setDirty();
    }

    // Wide guards can overlap an adjacent slope or a block from a building template.
    static boolean relocate(ServerLevel level,Mob mob,BlockPos home) {
        var previous=mob.position();
        for(var pos:BlockPos.withinManhattan(home,6)) {
            var floor=pos.below();
            if(!level.hasChunkAt(pos) || !level.getBlockState(floor).isCollisionShapeFullBlock(level,floor)) continue;
            mob.snapTo(pos,0,0);
            if(level.noBlockCollision(mob,mob.getBoundingBox())) return true;
        }
        mob.snapTo(previous.x,previous.y,previous.z);
        return false;
    }

    private void discover(ServerPlayer player,Encounters.Room room,int id) {
        var seen=viewers.get(player).seen;
        if(seen.get(id) || !room.alive(id)) return;
        seen.set(id);
        dev.endless.ui.Codex.discoverEnemies(player,List.of(room.entry(id).spawn()));
    }

    private void finale(ServerPlayer player,Encounters.Room room) {
        if(room.cleared() || player.isSpectator() || player.level().getDifficulty()==Difficulty.PEACEFUL) return;
        int center=boss();
        var level=player.level();
        if(player.distanceToSqr(Vec3.atCenterOf(feet(center)))>40*40) return;
        int first=room.data().getIntOr("boss_index",room.size());
        for(int id=first;id<room.size();id++) {
            if(!room.accepts(id)) continue;
            int n=id-first;
            int p=n==0?center:center+((n-1)%4*3-4)+((n-1)/4*3-4)*SIZE;
            var home=feet(p);
            if(level.getEntity(room.enemyId(id)) instanceof Mob mob) {
                if(mob.isAlive() && mob.distanceToSqr(Vec3.atCenterOf(home))>28*28) {
                    mob.setTarget(null);
                    relocate(level,mob,home);
                    mob.resetFallDistance();
                }
            } else if(built[tile(p)]!=0 && Arena.entitiesLoaded(level,home,2)
                    && Arena.trySpawn(level,room,home,id) && room.accepts(id)) {
                room.roster().update(id,Encounters.State.ALIVE);
                Encounters.of(level).setDirty();
            }
            discover(player,room,id);
        }
    }

    Vec3 start(ServerLevel level,Encounters.Room room) {
        if(campaign(room) && (room.cleared() || room.data().getBooleanOr("boss_rush",false))) {
            build(level,room,tile(boss()));
            var spawn = room.cleared() ? feet(boss()) : feet(boss()).south(6);
            build(level,room,tile(local(spawn)));
            return Vec3.atBottomCenterOf(spawn);
        }
        int p=index(map.entrance().x(),map.entrance().z());
        build(level,room,tile(p));
        return Vec3.atBottomCenterOf(feet(p));
    }

    private void build(ServerLevel level,Encounters.Room room,int tile) {
        if(built[tile]!=0) return;
        int left=tile%SIDE*16, top=tile/SIDE*16;
        var at=new BlockPos.MutableBlockPos();
        if(mineLayout!=null) mineLayout.build(tile,chunk);
        else if(layout!=null) layout.build(tile,chunk);
        else for(int i=0;i<chunk.length;i++)
            chunk[i]=legacyTerrain[index(left+i%16,top+i/16%16)+i/256*LAYER]*8;
        for(int i=0;i<chunk.length;i++) {
            if(chunk[i]==0) continue;
            at.set(origin.getX()+left+i%16,origin.getY()+i/256,origin.getZ()+top+i/16%16);
            level.setBlock(at,palette[chunk[i]],FLAGS);
        }
        if (bench>=0 && tile(bench)==tile) level.setBlock(feet(bench), ArcaneBench.BLOCK.get().defaultBlockState(), FLAGS);
        built[tile]=1;
        room.data().putByteArray(BUILT,built);
        Encounters.of(level).setDirty();
    }

    private void buildBoundary(ServerLevel level,Encounters.Room room,int u,int v) {
        if(boundary==null) boundary=new ForestBoundary(map);
        boundary.build(u,v);
        var at=new BlockPos.MutableBlockPos();
        for(int i=0;i<boundary.blocks.length;i++) {
            int cell=boundary.blocks[i];
            if(cell==0) continue;
            var state=switch(cell) {
                case ForestBoundary.WALL -> BARRIER;
                case ForestBoundary.WET_WALL -> WATER_BARRIER;
                case ForestBoundary.SNOW -> Blocks.SNOW_BLOCK.defaultBlockState();
                default -> palette[cell];
            };
            at.set(origin.getX()+u*16+i%16,origin.getY()+i/256,origin.getZ()+v*16+i/16%16);
            level.setBlock(at,state,FLAGS);
        }
        borderBuilt[ForestBoundary.tile(u,v)]=1;
        room.data().putByteArray(BORDER,borderBuilt);
        Encounters.of(level).setDirty();
    }

    private static final int REVEAL_TICKS=100;
    private static final int GUARD_RADIUS=14;
    private static final int GUARD_DISENGAGE_TICKS=60;

    private boolean guardInCombat(Mob mob) {
        var target=mob.getTarget();
        if(target!=null && target.isAlive() && target.level()==mob.level() && !target.isSpectator()) {
            lastGuardTarget.put(mob,mob.tickCount);
            return true;
        }
        // Allow time to reacquire a target or retaliate after being hit from outside the camp.
        int lastHit=Math.max(mob.getLastHurtByMobTimestamp(),mob.getLastHurtMobTimestamp());
        int lastCombat=Math.max(lastHit,lastGuardTarget.getOrDefault(mob,0));
        return lastCombat>0 && mob.tickCount-lastCombat<GUARD_DISENGAGE_TICKS;
    }

    private static boolean inRange(Camp camp,int p,int radius) {
        for(int box:camp.chests()) {
            int dx=x(box)-x(p),dz=z(box)-z(p);
            if(dx*dx+dz*dz>radius*radius) return false;
        }
        return true;
    }

    private static int guardPost(Camp camp,Guard guard) {
        int p=guard.pos();
        if(inRange(camp,p,GUARD_RADIUS-2)) return p;
        // Old layouts could scatter scouts over 20 blocks away. Keep saved boxes and terrain intact.
        int a=camp.chests().getFirst(),b=camp.chests().getLast();
        int cx=(x(a)+x(b))/2,cz=(z(a)+z(b))/2;
        for(int i=8;i>=0;i--) {
            int candidate=index(cx+(x(p)-cx)*i/10,cz+(z(p)-cz)*i/10);
            if(inRange(camp,candidate,GUARD_RADIUS-2)) return candidate;
        }
        return index(cx,cz);
    }

    private static void glow(Mob mob,int ticks) {
        if(mob.isAlive() && ticks>0) mob.addEffect(new MobEffectInstance(MobEffects.GLOWING,ticks,0,false,false,false));
    }

    private void reveal(ServerLevel level,Encounters.Room room,Camp camp) {
        revealUntil.put(camp.center(),level.getGameTime()+REVEAL_TICKS);
        for(var guard:camp.guards()) if(room.accepts(guard.id())
                && level.getEntity(room.enemyId(guard.id())) instanceof Mob mob) glow(mob,REVEAL_TICKS);
    }

    void tick(ServerPlayer player,Encounters.Room room) {
        var level=player.level();
        int p=local(player.blockPosition());
        if(p<0 || player.getY()<origin.getY()-4) {
            RoomLab.teleport(player,level,start(level,room),180,0);
            return;
        }
        // The whole plan exists at entry. Stream terrain nearest first, within the player's loaded chunks.
        if(!viewers.containsKey(player)) {
            viewers.put(player,new Viewer());
            if(chart==null) chart=ForestChart.from(map);
            PacketDistributor.sendToPlayer(player,new ForestMapSync(origin.getX(),origin.getZ(),chart,map.cursed));
        }
        if(map.cursed && player.tickCount%9==0) {
            var random=player.getRandom();
            int x=x(p)+random.nextInt(29)-14,z=z(p)+random.nextInt(29)-14;
            if(x>=0 && z>=0 && x<SIZE && z<SIZE && built[tile(index(x,z))]!=0) {
                var at=feet(index(x,z));
                level.sendParticles(player,random.nextInt(5)==0?net.minecraft.core.particles.ParticleTypes.SOUL:
                        net.minecraft.core.particles.ParticleTypes.SOUL_FIRE_FLAME,false,false,
                        at.getX()+.5,at.getY()+.5,at.getZ()+.5,2,.35,.25,.35,.015);
            }
        }
        if(checkBench && level.hasChunkAt(feet(bench))) {
            var at=feet(bench);
            if(level.isEmptyBlock(at) && !level.isEmptyBlock(at.below()))
                level.setBlock(at,ArcaneBench.BLOCK.get().defaultBlockState(),FLAGS);
            checkBench=false;
        }
        if(!backfill.isEmpty()) backfill.removeIf(box->{
            BlockPos at=feet(box);
            if(!level.hasChunkAt(at)) return false;
            if(level.isEmptyBlock(at) && level.isEmptyBlock(at.above()) && !level.isEmptyBlock(at.below()))
                level.setBlock(at,RewardChest.BLOCK.get().defaultBlockState(),FLAGS);
            return true;
        });
        int budget=2;
        int cx=x(p)/16,cz=z(p)/16;
        for(int r=0;r<=8 && budget>0;r++) {
            for(int dx=-r;dx<=r && budget>0;dx++) for(int dz=-r;dz<=r && budget>0;dz++) {
                if(Math.max(Math.abs(dx),Math.abs(dz))!=r) continue;
                int u=cx+dx,v=cz+dz;
                int pad=mineLayout==null?ForestBoundary.PAD:0;
                if(u < -pad || v < -pad || u>=SIDE+pad || v>=SIDE+pad) continue;
                boolean outside=u<0 || v<0 || u>=SIDE || v>=SIDE;
                if(mineLayout!=null && !mineLayout.occupied(u+v*SIDE)) continue;
                if(outside ? borderBuilt[ForestBoundary.tile(u,v)]!=0 : built[u+v*SIDE]!=0) continue;
                if(r>1 && !level.hasChunk((origin.getX()>>4)+u,(origin.getZ()>>4)+v)) continue;
                if(outside) buildBoundary(level,room,u,v);
                else build(level,room,u+v*SIDE);
                budget--;
            }
        }
        events(player,room,p);
        if(player.tickCount%10!=0) return;
        progress(player,room,p);
        if(campaign(room)) finale(player,room);
        trader(player,room);
        wanderers(level,room);
        for(Camp camp:map.camps) {
            double distance=player.distanceToSqr(Vec3.atCenterOf(feet(camp.center())));
            if(distance>96*96) continue;
            boolean near=distance<48*48;
            // A chunk may already have been sent when the new block entity was placed.
            if(near && player.tickCount%20==0) for(int box:camp.chests()) {
                if(built[tile(box)]!=0 && !room.data().contains(lootKey(room,player,box)))
                    RewardChest.locked(player,feet(box),!unlocked(camp,room));
            }
            if(level.getDifficulty()==Difficulty.PEACEFUL) continue;
            for(Guard guard:camp.guards()) {
                int id=guard.id();
                if(!room.accepts(id)) continue;
                int post=guardPost(camp,guard);
                BlockPos home=feet(post).above(post==guard.pos()?guard.lift():0);
                var entity=level.getEntity(room.enemyId(id));
                if(entity==null && near && built[tile(post)]!=0 && Arena.entitiesLoaded(level,home,2)
                        && Arena.trySpawn(level,room,home,id) && room.accepts(id)) {
                    room.roster().update(id,Encounters.State.ALIVE);
                    Encounters.of(level).setDirty();
                    entity=level.getEntity(room.enemyId(id));
                }
                if(entity instanceof Mob mob && mob.isAlive()) {
                    if(guardInCombat(mob)) {
                        // MeleeAttackGoal also checks whether its target is inside the mob's home.
                        mob.clearHome();
                    } else {
                        mob.setHomeTo(feet(camp.center()),GUARD_RADIUS);
                        int at=local(mob.blockPosition());
                        boolean outside=at<0 || !inRange(camp,at,GUARD_RADIUS) || Math.abs(mob.getY()-home.getY())>10;
                        if(outside && built[tile(post)]!=0 && level.hasChunkAt(home) && relocate(level,mob,home)) {
                            mob.getNavigation().stop();
                            mob.resetFallDistance();
                        }
                    }
                    long remaining=revealUntil.getOrDefault(camp.center(),0L)-level.getGameTime();
                    if(remaining>0 && !mob.hasEffect(MobEffects.GLOWING)) glow(mob,(int)remaining);
                }
                if(near && campaign(room)) discover(player,room,id);
            }
        }
    }

    private static final int WANDERERS_NEAR_PLAYER=3;
    private static final int WANDERER_MIN_DELAY=9*20, WANDERER_MAX_DELAY=15*20;

    // Reserve a few temporary IDs after the fixed roster. Combat and spells recognise them as
    // stage enemies, but roster.accepts, guard progress and the encounter loot rolls exclude them.
    private static int wandererLimit(Encounters.Room room) {
        return Math.clamp(room.partySize()+4,5,8);
    }

    private static void clearWanderers(ServerLevel level,Encounters.Room room) {
        for(int i=0;i<wandererLimit(room);i++) {
            if(level.getEntity(room.enemyId(room.size()+i)) instanceof Mob mob) mob.discard();
        }
    }

    private void wanderers(ServerLevel level,Encounters.Room room) {
        long now=level.getGameTime();
        if(nextWanderer<0) nextWanderer=now+5*20;
        if(now<nextWanderer) return;
        nextWanderer=now+100;
        if(room.cleared() || room.data().getBooleanOr("boss_rush",false)
                || level.getDifficulty()==Difficulty.PEACEFUL) return;
        var players=level.players().stream().filter(p->contains(p.blockPosition()) && canUse(p,room)).toList();
        if(players.isEmpty()) return;
        int free=-1;
        var active=new ArrayList<Mob>();
        for(int i=0;i<wandererLimit(room);i++) {
            int id=room.size()+i;
            var entity=level.getEntity(room.enemyId(id));
            if(entity==null) free=id;
            else if(entity instanceof Mob mob && mob.isAlive()) {
                if(mob.getTarget()==null && players.stream().noneMatch(p->p.distanceToSqr(mob)<80*80))
                    mob.discard();
                else active.add(mob);
            }
        }
        if(free<0) return;
        var crowded=players.stream().filter(p->active.stream().filter(m->p.distanceToSqr(m)<56*56)
                .count()>=WANDERERS_NEAR_PLAYER).toList();
        var random=level.getRandom();
        int offset=random.nextInt(players.size());
        for(int i=0;i<players.size();i++) {
            var player=players.get((i+offset)%players.size());
            if(crowded.contains(player)) continue;
            int center=local(player.blockPosition());
            for(int attempt=0;attempt<32;attempt++) {
                // Axial samples also find the narrow, straight galleries of the mine.
                double angle=map.mine!=null && attempt%2==0 ? random.nextInt(4)*Math.PI/2 : random.nextDouble()*Math.PI*2;
                int radius=25+random.nextInt(20);
                int u=x(center)+(int)Math.round(radius*Math.cos(angle));
                int v=z(center)+(int)Math.round(radius*Math.sin(angle));
                if(u<8 || v<8 || u>=SIZE-8 || v>=SIZE-8) continue;
                int at=index(u,v);
                if(built[tile(at)]==0 || !roamingGround(at)) continue;
                var pos=feet(at);
                if(Math.abs(pos.getY()-player.getBlockY())>8 || !level.hasChunkAt(pos)
                        || !Arena.entitiesLoaded(level,pos,1)) continue;
                var point=Vec3.atBottomCenterOf(pos);
                if(players.stream().anyMatch(p->p.distanceToSqr(point)<24*24 ||
                        p.distanceToSqr(point)<36*36 && point.subtract(p.position()).normalize().dot(p.getLookAngle())>.55)
                        || crowded.stream().anyMatch(p->p.distanceToSqr(point)<56*56)
                        || active.stream().anyMatch(m->m.distanceToSqr(point)<14*14)) continue;
                var floor=level.getBlockState(pos.below());
                if(!floor.isCollisionShapeFullBlock(level,pos.below()) || !floor.getFluidState().isEmpty()
                        || !level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) continue;
                Species species=map.cursed ? (random.nextInt(3)==0?Species.STRAY:Species.SKELETON)
                        : map.mine!=null ? (random.nextBoolean()?Species.HUSK:Species.CRICKET)
                        : random.nextInt(4)==0?Species.BOAT_DOG:Species.CRICKET;
                var spec=new RoomSpawns.Spawn(Identifier.parse(species.entity),"normal");
                if(!Arena.trySpawn(level,room,pos,free,spec)) continue;
                if(campaign(room)) for(var nearby:players) {
                    if(nearby.distanceToSqr(point)<48*48) dev.endless.ui.Codex.discoverEnemies(nearby,List.of(spec));
                }
                nextWanderer=now+random.nextInt(WANDERER_MIN_DELAY,WANDERER_MAX_DELAY+1);
                return;
            }
        }
    }

    private boolean roamingGround(int at) {
        if(map.mine!=null && (map.mine.roof[at]==0 || map.mine.walk(at)<MinePlan.TRACK)) return false;
        if(map.water(at) || map.tree(at)!=0 || closeTo(at,boss(),48)
                || closeTo(at,index(map.entrance().x(),map.entrance().z()),32)) return false;
        for(var camp:map.camps) if(closeTo(at,camp.center(),24)) return false;
        for(var point:map.interests) {
            int gap=switch(point.kind()) {
                case TRADER,REST -> 28;
                case TREASURE,SPRING -> 18;
                default -> 12;
            };
            if(closeTo(at,point.pos(),gap)) return false;
        }
        for(int secret:secrets) if(closeTo(at,secret,16)) return false;
        return true;
    }

    private static boolean closeTo(int a,int b,int radius) {
        int dx=x(a)-x(b),dz=z(a)-z(b);
        return dx*dx+dz*dz<radius*radius;
    }

    private static final String MERCHANT_DEPTH="endless.forest_trader_depth";
    private static final String MERCHANT_SLOT="endless.forest_trader_slot";

    static boolean staleTrader(ServerLevel level,Mob mob) {
        if((level.dimension()!=RoomLab.DIMENSION && level.dimension()!=Arena.DIMENSION) || !mob.getPersistentData().contains(MERCHANT_SLOT)) return false;
        var room=Encounters.of(level).get(mob.getPersistentData().getIntOr(MERCHANT_SLOT,-1),mob.getPersistentData().getIntOr(MERCHANT_DEPTH,0));
        return !is(room) || !current(room) || !room.enemyId(mob.getPersistentData().getIntOr("forest_npc",-1)).equals(mob.getUUID())
                || room.data().getBooleanOr("retired",false);
    }

    private void trader(ServerPlayer player,Encounters.Room room) {
        var level=player.level();
        BlockPos stall=feet(merchant.pos());
        if(built[tile(merchant.pos())]==0 || player.distanceToSqr(Vec3.atCenterOf(stall))>64*64
                || !level.areEntitiesLoaded(ChunkPos.pack(stall))) return;
        var id=room.enemyId(-1);
        if(level.getEntity(id) instanceof WanderingTrader existing) {
            if(!existing.getPersistentData().getBooleanOr("endless_weapon_shop",false))
                coinOffers(existing,player,room);
            return;
        }
        if(level.getEntity(id)!=null) return;
        var npc=EntityTypes.WANDERING_TRADER.create(level,EntitySpawnReason.EVENT);
        if(npc==null) return;
        npc.setUUID(id);
        npc.getPersistentData().putInt(MERCHANT_SLOT,room.slot());
        npc.getPersistentData().putInt(MERCHANT_DEPTH,room.depth());
        npc.setPersistenceRequired();
        npc.setPermanentlyInvulnerable(true);
        npc.setNoAi(true);
        int f=merchant.forward();
        float yaw=f==SIZE?0:f==-SIZE?180:f==1?-90:90;
        npc.snapTo(stall,yaw,0);
        npc.setYHeadRot(yaw);
        npc.setYBodyRot(yaw);
        coinOffers(npc,player,room);
        level.addFreshEntity(npc);
    }

    private static void coinOffers(WanderingTrader npc,ServerPlayer player,Encounters.Room room) {
        var offers=npc.getOffers();
        var coin=ArsenalItems.GOLD_COIN.get();
        // A trader saved with the old coin stock keeps the remaining uses of its supplies.
        if(!npc.getPersistentData().getBooleanOr("endless_coin_shop",false)) {
            offers.clear();
            offers.add(new MerchantOffer(new ItemCost(coin),new ItemStack(Items.BREAD,4),6,0,0f));
            offers.add(new MerchantOffer(new ItemCost(coin),new ItemStack(Items.TORCH,12),6,0,0f));
            offers.add(new MerchantOffer(new ItemCost(coin),new ItemStack(Items.COOKED_BEEF,5),4,0,0f));
            offers.add(new MerchantOffer(new ItemCost(coin,2),new ItemStack(Items.GOLDEN_APPLE),2,0,0f));
            npc.getPersistentData().putBoolean("endless_coin_shop",true);
        }
        var weapon=ShopStock.weapon(player,room.depth(),new java.util.SplittableRandom(room.roomSeed() ^ 0xc1dfaf609de237a1L));
        offers.add(new MerchantOffer(new ItemCost(coin,weapon.coinPrice()),weapon.stack(),1,0,0f));
        npc.getPersistentData().putBoolean("endless_weapon_shop",true);
    }

    private static void save(ServerLevel level,Encounters.Room room,String key,long value) {
        room.data().putLong(key,value);
        Encounters.of(level).setDirty();
    }

    private static String visitKey(ServerPlayer player,int p) {
        return "forest_visit_"+p+"_"+player.getUUID();
    }

    private static void visited(ServerPlayer player,Encounters.Room room,int p) {
        String key=visitKey(player,p);
        if(!room.data().contains(key)) save(player.level(),room,key,1);
    }

    private void progress(ServerPlayer player,Encounters.Room room,int here) {
        var viewer=viewers.get(player);
        var done=(BitSet)viewer.completed.clone();
        var data=room.data();
        // The public chart lists interests in map order, followed by start and boss.
        for(int i=0;i<map.interests.size();i++) {
            if(done.get(i)) continue;
            var pt=map.interests.get(i);
            int p=pt.pos();
            boolean complete=switch(pt.kind()) {
                case CAMP -> unlocked(campsByCenter.get(p),room);
                case TREASURE,CABIN,STOREHOUSE,RUIN -> data.contains(lootKey(room,player,p))
                        && (pt.feature()!=Feature.WRECK || data.contains(lootKey(room,player,pt.at(0,-3))));
                case TRADER -> data.contains(visitKey(player,p));
                case REST -> data.contains(visitKey(player,p)) || pt.feature()==Feature.SMITH && data.contains("repaired");
                case SPRING -> data.contains("spring_"+p);
                case TRAIL -> {
                    if(Math.hypot(x(here)-x(p),z(here)-z(p))<=5) visited(player,room,p);
                    yield data.contains(visitKey(player,p));
                }
                case EVENT -> switch(pt.feature()) {
                    case FLOWER -> data.contains("picked_fruit");
                    case BELL -> data.contains("next_bell");
                    case RAIN -> data.contains("rain_start") && (player.level().getGameTime()-data.getLongOr("rain_start",0)>=800
                            || data.contains(visitKey(player,p)));
                    default -> false;
                };
            };
            if(complete) done.set(i);
        }
        if(campaign(room) && room.cleared()) done.set(chart.marks().size()-1);
        if(!viewer.completed.equals(done)) {
            viewer.completed=done;
            PacketDistributor.sendToPlayer(player,new ForestMapSync.Progress(origin.getX(),origin.getZ(),done));
        }
    }

    private void events(ServerPlayer player,Encounters.Room room,int p) {
        var level=player.level();
        long now=level.getGameTime();
        for(Point pt:map.interests) {
            if(pt.feature()==Feature.BASIC) continue;
            int dx=x(p)-x(pt.pos()),dz=z(p)-z(pt.pos());
            if(pt.feature()==Feature.SMITH && player.tickCount%20==0) smith(level,room,pt,dx*dx+dz*dz<1600);
            if(dx*dx+dz*dz>144) continue;
            if(pt.feature()==Feature.BOUNCE && player.onGround() && !player.isShiftKeyDown()
                    && level.getBlockState(player.blockPosition().below()).is(Blocks.SLIME_BLOCK)
                    && now>=room.data().getLongOr("bounce",0L)) {
                player.setDeltaMovement(player.getDeltaMovement().add(0,0.95,0));
                player.needsSync=true;
                player.resetFallDistance();
                room.data().putLong("bounce",now+10);
            }
            if(pt.feature()!=Feature.RAIN || player.tickCount%5!=0 || !builtAround(pt)) continue;
            if(!room.data().contains("rain_start")) save(level,room,"rain_start",now);
            long t=now-room.data().getLongOr("rain_start",now);
            var center=feet(pt.pos());
            if(t<800) level.sendParticles(net.minecraft.core.particles.ParticleTypes.DRIPPING_WATER,
                    center.getX()+.5,center.getY()+5,center.getZ()+.5,42,4,1,4,.01);
            for(int j=0;j<6;j++) {
                BlockPos crop=feet(mushroom(pt,j));
                var state=level.getBlockState(crop);
                if(t>=800) {
                    if(state.is(Blocks.RED_MUSHROOM) || state.is(Blocks.BROWN_MUSHROOM))
                        level.setBlock(crop,Blocks.AIR.defaultBlockState(),FLAGS);
                } else if(t>=j*60 && !room.data().contains("rain_"+j) && state.isAir()) {
                    level.setBlock(crop.below(),Blocks.PODZOL.defaultBlockState(),FLAGS);
                    level.setBlock(crop,(j%2==0?Blocks.RED_MUSHROOM:Blocks.BROWN_MUSHROOM).defaultBlockState(),FLAGS);
                    save(level,room,"rain_"+j,now);
                }
            }
        }
    }
    private int mushroom(Point pt,int j) { return pt.at(j%2==0?-2:2,(j/2-1)*3); }
    private boolean builtAround(Point pt) {
        for(int a:new int[]{-7,7}) for(int b:new int[]{-7,7}) if(built[tile(pt.at(a,b))]==0) return false;
        return true;
    }

    private void smith(ServerLevel level,Encounters.Room room,Point pt,boolean near) {
        BlockPos stall=feet(pt.at(0,-4));
        if(!near || built[tile(pt.at(0,-4))]==0 || !level.areEntitiesLoaded(ChunkPos.pack(stall))) return;
        var id=room.enemyId(-2);
        var current=level.getEntity(id);
        long day=level.getOverworldClockTime();
        if(!room.data().contains("smith_until")) save(level,room,"smith_until",day+24000-Math.floorMod(day,24000));
        if(day>=room.data().getLongOr("smith_until",0)) {
            if(current!=null) current.discard();
            return;
        }
        if(current!=null) return;
        var npc=EntityTypes.VILLAGER.create(level,EntitySpawnReason.EVENT);
        if(npc==null) return;
        npc.setVillagerData(npc.getVillagerData().withProfession(level.registryAccess(),
                net.minecraft.world.entity.npc.villager.VillagerProfession.TOOLSMITH));
        npc.setUUID(id);
        npc.getPersistentData().putInt(MERCHANT_SLOT,room.slot());
        npc.getPersistentData().putInt(MERCHANT_DEPTH,room.depth());
        npc.getPersistentData().putInt("forest_npc",-2);
        npc.setNoAi(true);
        npc.setPersistenceRequired();
        npc.setPermanentlyInvulnerable(true);
        int f=pt.forward();
        float yaw=f==SIZE?0:f==-SIZE?180:f==1?-90:90;
        npc.snapTo(stall,yaw,0);
        npc.setYBodyRot(yaw);
        npc.setYHeadRot(yaw);
        level.addFreshEntity(npc);
    }

    static boolean npcInteraction(ServerPlayer player,net.minecraft.world.entity.Entity target) {
        if((!RoomLab.inside(player) && player.level().dimension()!=Arena.DIMENSION)
                || !target.getPersistentData().contains(MERCHANT_SLOT)) return false;
        var room=Encounters.of(player.level()).at(target.blockPosition());
        if(!is(room) || !current(room) || !canUse(player,room) || !player.isWithinEntityInteractionRange(target,0)) return false;
        if(room.enemyId(-1).equals(target.getUUID())) {
            visited(player,room,of(room).merchant.pos());
            return false; // Let the merchant open its normal trading menu.
        }
        if(!room.enemyId(-2).equals(target.getUUID())) return false;
        repair(player,room);
        return true;
    }
    private static void repair(ServerPlayer player,Encounters.Room room) {
        var gear=player.getMainHandItem();
        if(!gear.isDamaged() || room.data().contains("repaired")
                || player.level().getOverworldClockTime()>=room.data().getLongOr("smith_until",0)) return;
        var inv=player.getInventory();
        for(int slot=0;slot<inv.getContainerSize();slot++) if(inv.getItem(slot).is(Items.IRON_INGOT)) {
            inv.getItem(slot).shrink(1);
            gear.setDamageValue(0);
            inv.setChanged();
            save(player.level(),room,"repaired",1);
            player.level().playSound(null,player.blockPosition(),SoundEvents.ANVIL_USE,SoundSource.BLOCKS,.6f,1);
            return;
        }
    }

    private void rally(ServerPlayer player,Encounters.Room room,BlockPos bell) {
        var level=player.level();
        if(level.getGameTime()<room.data().getLongOr("next_bell",0)) return;
        ((net.minecraft.world.level.block.BellBlock)Blocks.BELL).attemptToRing(level,bell,null);
        if(level.getDifficulty()==Difficulty.PEACEFUL) return;
        save(level,room,"next_bell",level.getGameTime()+600);
        // The bell summons its own swarm. Chest defenders never leave their camps.
        for(int i=0;i<8;i++) {
            double angle=i*Math.PI/4;
            var ground=bell.offset((int)Math.round(6*Math.cos(angle)),-7,(int)Math.round(6*Math.sin(angle)));
            if(!level.isEmptyBlock(ground) || !level.isEmptyBlock(ground.above()) || level.isEmptyBlock(ground.below())) continue;
            var mob=RoundCricket.create(level);
            if(mob==null) continue;
            mob.snapTo(ground,0,0);
            mob.getPersistentData().putInt(MERCHANT_SLOT,room.slot());
            mob.getPersistentData().putInt(MERCHANT_DEPTH,room.depth());
            mob.getPersistentData().putInt("forest_npc",-3);
            if(level.addFreshEntity(mob)) mob.setTarget(player);
        }
    }

    private void flower(ServerPlayer player,Encounters.Room room,BlockPos pos) {
        if(room.data().contains("picked_fruit")) return;
        var level=player.level();
        var hand=player.getMainHandItem();
        int fed=(int)room.data().getLongOr("fed",0);
        if(hand.isEmpty() && fed>0) {
            if(!player.addItem(new ItemStack(fed>=5?Items.GOLDEN_APPLE:fed>=3?Items.GOLDEN_CARROT:Items.APPLE))) return;
            save(level,room,"picked_fruit",1);
            level.setBlock(pos,Blocks.MOSS_BLOCK.defaultBlockState(),FLAGS);
        } else if(fed<5 && (hand.is(Items.APPLE) || hand.is(Items.BREAD) || hand.is(Items.WHEAT_SEEDS)
                || hand.is(Items.ROTTEN_FLESH) || hand.is(Items.RED_MUSHROOM))) {
            hand.shrink(1);
            save(level,room,"fed",fed+1);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                    pos.getX()+.5,pos.getY()+1.4,pos.getZ()+.5,10,.4,.3,.4,0);
            if(fed>=2 && player.getRandom().nextBoolean() && level.getDifficulty()!=Difficulty.PEACEFUL) {
                for(int j=0;j<3;j++) {
                    var mob=RoundCricket.create(level);
                    if(mob==null) continue;
                    mob.snapTo(pos.offset(j*2-2,0,5),0,0);
                    mob.getPersistentData().putInt(MERCHANT_SLOT,room.slot());
                    mob.getPersistentData().putInt(MERCHANT_DEPTH,room.depth());
                    mob.getPersistentData().putInt("forest_npc",-3);
                    level.addFreshEntity(mob);
                }
            }
        }
    }

    boolean visit(ServerPlayer player,Encounters.Room room,BlockPos pos) {
        int p=local(pos);
        if(p<0 || !player.isWithinBlockInteractionRange(pos,0)) return false;
        var level=player.level();
        var block=level.getBlockState(pos);
        for(Point pt:map.interests) {
            if(pt.feature()==Feature.BELL && pt.pos()==p && pos.equals(feet(p).above(7)) && block.is(Blocks.BELL)) {
                rally(player,room,pos);
                return true;
            }
            if(!feet(p).equals(pos)) continue;
            if(pt.feature()==Feature.SMITH && p==pt.at(-2,-4) && block.is(Blocks.ANVIL)) {
                repair(player,room);
                return true;
            }
            if(pt.feature()==Feature.FLOWER && p==pt.pos() && block.is(Blocks.HONEY_BLOCK)) {
                flower(player,room,pos);
                return true;
            }
            if(pt.feature()==Feature.RAIN && (block.is(Blocks.RED_MUSHROOM)||block.is(Blocks.BROWN_MUSHROOM))
                    && level.getGameTime()-room.data().getLongOr("rain_start",-1000)<800) {
                for(int j=0;j<6;j++) if(p==mushroom(pt,j) && room.data().getLongOr("rain_"+j,-1)>0) {
                    if(player.addItem(new ItemStack(Items.MUSHROOM_STEW))) {
                        level.setBlock(pos,Blocks.AIR.defaultBlockState(),FLAGS);
                        save(level,room,"rain_"+j,-1);
                        visited(player,room,pt.pos());
                        player.addEffect(new MobEffectInstance(MobEffects.SPEED,400,0));
                    }
                    return true;
                }
            }
        }
        if(!feet(p).equals(pos)) return false;
        for(Point point:map.interests) if(point.pos()==p) {
            if(point.kind()==Kind.REST && player.level().getBlockState(pos).is(Blocks.CAMPFIRE)) {
                visited(player,room,p);
                player.heal(player.getMaxHealth());
                player.getFoodData().eat(20,0.5f);
                player.level().playSound(null,pos,SoundEvents.FIRE_EXTINGUISH,SoundSource.BLOCKS,.35f,1.4f);
                return true;
            }
            if(point.kind()==Kind.SPRING && player.level().getBlockState(pos).is(Blocks.SEA_LANTERN)) {
                String key="spring_"+p;
                if(!room.data().contains(key)) {
                    player.addEffect(new MobEffectInstance(MobEffects.SPEED,20*90,0));
                    player.level().playSound(null,pos,SoundEvents.EXPERIENCE_ORB_PICKUP,SoundSource.BLOCKS,.6f,1.2f);
                    room.data().putBoolean(key,true);
                    Encounters.of(player.level()).setDirty();
                }
                return true;
            }
        }
        return false;
    }

    private SimpleContainer localLoot(Point pt,int p) {
        SimpleContainer loot=pt.building()?supplies(p):new SimpleContainer(RoomRewards.CHEST_SIZE);
        var item=switch(pt.feature()) {
            case NEST -> ArsenalItems.GOLD_COIN.get();
            case WELL -> Items.GOLD_INGOT;
            case SPLIT -> Items.DIAMOND;
            case CELLAR -> Items.POTATO;
            case WRECK -> p==pt.pos()?Items.IRON_INGOT:ArsenalItems.GOLD_COIN.get();
            case POST -> Items.PAPER;
            case MILL -> Items.WHEAT;
            case APIARY -> Items.HONEY_BOTTLE;
            case RESIN -> Items.SLIME_BALL;
            case KILNS -> Items.CHARCOAL;
            case FISH -> Items.COOKED_COD;
            case LOOKOUT -> Items.SPYGLASS;
            case GLASSHOUSE -> Items.BONE_MEAL;
            case TREEHOUSE -> Items.IRON_CHESTPLATE;
            default -> Items.BREAD;
        };
        int amount=switch(pt.feature()) {
            case TREEHOUSE,LOOKOUT,SPLIT -> 1;
            case KILNS,CELLAR,MILL -> 7;
            default -> 3;
        };
        loot.setItem(12,new ItemStack(item,item==ArsenalItems.GOLD_COIN.get()?1:amount));
        switch(pt.feature()) {
            case NEST -> loot.setItem(14,new ItemStack(Items.AMETHYST_SHARD,2));
            case CELLAR -> {
                loot.setItem(14,new ItemStack(Items.BREAD,2));
                loot.setItem(15,new ItemStack(Items.WHEAT_SEEDS,5));
            }
            case POST -> {
                loot.setItem(14,new ItemStack(Items.STRING,4));
                if((map.seed&1)==0) {
                    var note=new ItemStack(Items.PAPER);
                    var target=map.interests.stream().filter(t->t.kind()==Kind.TREASURE)
                            .min(java.util.Comparator.comparingDouble(t->feet(t.pos()).distSqr(feet(p)))).orElseThrow();
                    note.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                            Component.literal("✉  X "+feet(target.pos()).getX()+"   Z "+feet(target.pos()).getZ()));
                    loot.setItem(16,note);
                }
            }
            case APIARY -> loot.setItem(14,new ItemStack(Items.HONEYCOMB,3));
            case RESIN,KILNS -> loot.setItem(14,new ItemStack(Items.IRON_INGOT,2));
            case FISH -> loot.setItem(14,new ItemStack(Items.OAK_BOAT));
            case GLASSHOUSE -> loot.setItem(14,new ItemStack(Items.CHERRY_SAPLING,2));
            default -> {}
        }
        return loot;
    }

    private SimpleContainer supplies(int p) {
        var rng=new java.util.SplittableRandom(map.seed^(0x91b7af76523L*p));
        var items=new SimpleContainer(RoomRewards.CHEST_SIZE);
        items.setItem(11,new ItemStack(rng.nextBoolean()?Items.APPLE:Items.BREAD,rng.nextInt(1,4)));
        if(rng.nextInt(3)==0) items.setItem(13,DungeonCoins.stack(1));
        items.setItem(15,new ItemStack(rng.nextBoolean()?Items.TORCH:Items.OAK_PLANKS,rng.nextInt(3,8)));
        return items;
    }

    static void retire(ServerLevel level,Encounters.Room room) {
        clearWanderers(level,room);
        var previous=CACHE.remove(room.generation());
        if(previous!=null) for(var viewer:previous.viewers.keySet())
            if(!viewer.hasDisconnected() && viewer.level()==level && previous.contains(viewer.blockPosition()))
                PacketDistributor.sendToPlayer(viewer,ForestMapSync.CLEAR);
        if(campaign(room)) for(int i=1;i<=2;i++) GateCaption.update(level,room,i,room.center(),"");
        room.data().putBoolean("retired",true);
        for(var mob:level.getEntitiesOfClass(RoundCricket.class,new net.minecraft.world.phys.AABB(room.center()).inflate(SIZE),
                e->e.getPersistentData().getIntOr("forest_npc",0)==-3
                        && e.getPersistentData().getIntOr(MERCHANT_SLOT,-1)==room.slot() && e.getPersistentData().getIntOr(MERCHANT_DEPTH,0)==room.depth())) mob.discard();
        Encounters.of(level).setDirty();
        for(int i=-2;i<room.size();i++) {
            var entity=level.getEntity(room.enemyId(i));
            if(entity instanceof Mob mob) mob.discard();
        }
    }

    // A slot stays reserved until all of its written chunks have been removed.
    static void clean(ServerLevel level,Encounters.Room room) {
        var rooms=Encounters.of(level);
        byte[] chunks=room.data().getByteArray(BUILT).orElseGet(()->new byte[0]);
        BlockPos base=base(room);
        int side=room.data().getIntOr("forest_size",512)/16;
        int height=room.data().getIntOr("forest_height",48);
        int budget=2;
        var at=new BlockPos.MutableBlockPos();
        // The outer scenery is tracked independently so existing maps need no tile-index migration.
        for(String key:List.of(BUILT,BORDER)) {
            if(key.equals(BORDER)) {
                chunks=room.data().getByteArray(BORDER).orElseGet(()->new byte[0]);
                side=ForestBoundary.SIDE;
                height=ForestBoundary.HEIGHT;
                base=base.offset(-16*ForestBoundary.PAD,0,-16*ForestBoundary.PAD);
            }
            for(int tile=0;tile<chunks.length;tile++) if(chunks[tile]!=0) {
                int left=base.getX()+tile%side*16,top=base.getZ()+tile/side*16;
                for(int z=top;z<top+16;z++) for(int x=left;x<left+16;x++) {
                    for(int y=0;y<height;y++) {
                        at.set(x,base.getY()+y,z);
                        if(!level.getBlockState(at).isAir()) level.setBlock(at,Blocks.AIR.defaultBlockState(),FLAGS);
                    }
                }
                chunks[tile]=0;
                if(--budget==0) {
                    room.data().putByteArray(key,chunks);
                    rooms.setDirty();
                    return;
                }
            }
            room.data().remove(key);
        }
        rooms.remove(room.slot(),room.depth());
    }

    private static boolean unlocked(Camp c,Encounters.Room room) {
        return c.unlocked(id->id<room.size() && room.entry(id).state()==Encounters.State.RESOLVED);
    }
    private static String key(int p) { return "forest_loot_"+p; }

    private static String lootKey(Encounters.Room room,ServerPlayer player,int p) {
        return campaign(room)?key(p)+"_"+player.getUUID():key(p);
    }

    void sync(ServerPlayer player,Encounters.Room room,ChunkPos chunk) {
        if(campaign(room) && room.cleared() && ChunkPos.containing(reward()).equals(chunk)
                && ExpeditionKit.hasReward(player,room.depth())) RewardChest.showOpened(player,reward(),false);
        for(int p:secrets) if(room.data().contains(lootKey(room,player,p)) && ChunkPos.containing(feet(p)).equals(chunk))
            RewardChest.showOpened(player,feet(p),false);
        for(Point pt:map.interests) if(pt.hasLoot()) {
            for(int box:pt.lootColumns()) if(room.data().contains(lootKey(room,player,box))
                    && ChunkPos.containing(loot(pt,box)).equals(chunk)) RewardChest.showOpened(player,loot(pt,box),false);
        }
        for(Camp c:map.camps) for(int p:c.chests()) {
            if(built[tile(p)]==0 || !ChunkPos.containing(feet(p)).equals(chunk)) continue;
            if(room.data().contains(lootKey(room,player,p))) RewardChest.showOpened(player,feet(p),false);
            else RewardChest.locked(player,feet(p),!unlocked(c,room));
        }
    }

    void defeated(ServerLevel level,Encounters.Room room,int guard) {
        int first=room.data().getIntOr("boss_index",room.size());
        if(campaign(room) && guard>=first) {
            for(int i=first;i<room.size();i++)
                if(room.entry(i).spawn().profile().equals("boss") && room.accepts(i)) return;
            room.data().putString("outcome","success");
            Encounters.of(level).setDirty();
            return;
        }
        for(Camp c:map.camps) {
            if(c.guards().stream().noneMatch(g->g.id()==guard) || !unlocked(c,room)) continue;
            for(int p:c.chests()) {
                for(var player:level.players()) if(player.distanceToSqr(Vec3.atCenterOf(feet(p)))<96*96)
                    RewardChest.locked(player,feet(p),false);
                level.playSound(null,feet(p),SoundEvents.IRON_TRAPDOOR_OPEN,SoundSource.BLOCKS,0.8f,1f);
            }
        }
    }

    void open(ServerPlayer player,Encounters.Room room,BlockPos pos) {
        int p=local(pos);
        if(p<0 || !player.isWithinBlockInteractionRange(pos,0)
                || player.containerMenu instanceof Vault) return;
        Camp camp=map.camps.stream().filter(c->c.chests().contains(p)).findFirst().orElse(null);
        Point free=map.interests.stream().filter(pt->pt.lootAt(p)).findFirst().orElse(null);
        boolean secret=secrets.contains(p);
        if(!secret && free==null && camp==null) return;
        if(!(free==null?feet(p):loot(free,p)).equals(pos)) return;
        if(camp!=null && !unlocked(camp,room)) {
            reveal(player.level(),room,camp);
            return;
        }
        String key=lootKey(room,player,p);
        SimpleContainer items;
        if(room.data().contains(key)) {
            items=new SimpleContainer(RoomRewards.CHEST_SIZE);
            var saved=room.data().getCompoundOrEmpty(key);
            for(int i=0;i<items.getContainerSize();i++) {
                var tag=saved.get(Integer.toString(i));
                if(tag!=null) {
                    var item=SavedStacks.read(player,tag);
                    if(!ArsenalItems.retired(item)) items.setItem(i,item);
                }
            }
        } else if(free!=null && free.feature()!=Feature.BASIC) {
            items=localLoot(free,p);
        } else if(free!=null && free.building()) {
            items=supplies(p);
        } else {
            items=RoomRewards.preview(player,map.seed^(0x9e3779b97f4a7c15L*p),room.depth(),
                    secret || free!=null?"treasure":camp.guards().size()>=7?"elite":"combat",pos);
        }
        if(!room.data().contains(key)) {
            // Multiple chests in one camp share a single coin reward.
            if(secret) items.addItem(DungeonCoins.stack(2));
            else if((camp!=null && camp.chests().getFirst()==p)
                    || (free!=null && free.kind()==Kind.TREASURE && free.feature()==Feature.BASIC))
                items.addItem(DungeonCoins.stack(1));
        }
        Runnable save=()->{
            var snapshot=new CompoundTag();
            for(int i=0;i<items.getContainerSize();i++) {
                var stack=items.getItem(i);
                if(!stack.isEmpty()) snapshot.put(Integer.toString(i),SavedStacks.save(player,stack));
            }
            room.data().put(key,snapshot);
            Encounters.of(player.level()).setDirty();
        };
        if(player.openMenu(new SimpleMenuProvider((id,inv,who)->new Vault(id,inv,items,room,pos,save),
                Component.translatable("endless.room.reward"))).isEmpty()) return;
        save.run();
        RewardChest.showOpened(player,pos,true);
        player.level().playSound(null,pos,SoundEvents.CHEST_OPEN,SoundSource.BLOCKS,.5f,1f);
    }

    private static final class Vault extends ChestMenu {
        private final Encounters.Room room;
        private final BlockPos pos;
        private final Runnable save;
        Vault(int id,Inventory inv,SimpleContainer items,Encounters.Room room,BlockPos pos,Runnable save) {
            super(MenuType.GENERIC_9x3,id,inv,items,3);
            this.room=room;
            this.pos=pos.immutable();
            this.save=save;
        }
        @Override protected Slot addSlot(Slot slot) {
            if(slot.getSection()!=Slot.Section.CONTAINER) return super.addSlot(slot);
            return super.addSlot(new Slot(slot.container,slot.getContainerSlot(),slot.x,slot.y,slot.getSection()) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public void onTake(Player viewer,ItemStack stack) {
                    super.onTake(viewer,stack);
                    if(campaign(room) && viewer instanceof ServerPlayer p && !stack.isEmpty())
                        dev.endless.ui.Codex.discoverGear(p,stack);
                }
            });
        }
        @Override public ItemStack quickMoveStack(Player viewer,int index) {
            return index<0 || index>=RoomRewards.CHEST_SIZE?ItemStack.EMPTY:super.quickMoveStack(viewer,index);
        }
        @Override public void clicked(int slot,int button,ContainerInput input,Player viewer) {
            if(!stillValid(viewer)) return;
            super.clicked(slot,button,input,viewer);
            save.run();
        }
        @Override public boolean stillValid(Player viewer) {
            return viewer instanceof ServerPlayer player && canUse(player,room)
                    && Encounters.of(player.level()).at(pos)==room && player.isWithinBlockInteractionRange(pos,0)
                    && player.level().getBlockState(pos).is(RewardChest.BLOCK.get());
        }
        @Override public void removed(Player viewer) {
            super.removed(viewer);
            if(viewer instanceof ServerPlayer player && (RoomLab.inside(player) || campaign(room))) {
                save.run();
                RewardChest.showOpened(player,pos,false);
                player.level().playSound(null,pos,SoundEvents.CHEST_CLOSE,SoundSource.BLOCKS,.5f,1f);
            }
        }
    }
}
