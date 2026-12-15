package dev.endless.world;

import com.google.gson.*;
import dev.endless.housing.SpongeRoom;
import java.io.*;
import java.util.*;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestLibrary.*;

/** Server data packs supply both the manifest and Sponge v2/v3 schematics. */
final class ForestTemplates {
    private static final String ROOT=TemplateFiles.BASE;
    private static final Map<ResourceManager,ForestLibrary> CACHE=new WeakHashMap<>();
    private final Map<String,SpongeRoom> files=new HashMap<>();
    private final List<String> extra=new ArrayList<>();
    private final Map<BlockState,Integer> ids=new IdentityHashMap<>();
    private final ServerLevel level;
    private String root=ROOT;

    private ForestTemplates(ServerLevel level) {
        this.level=level;
        for(int i=0;i<ForestBlocks.count();i++) ids.put(baseState(i),i);
    }
    static BlockState baseState(int id) {
        String name=ForestBlocks.name(id);
        Block block=BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(name.split("\\[",2)[0])).orElseThrow();
        var state=block.defaultBlockState();
        if(block instanceof LeavesBlock) state=state.setValue(LeavesBlock.PERSISTENT,true);
        if(name.contains("[hanging=true]")) state=state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HANGING,true);
        return state;
    }
    static BlockState[] palette(ForestLibrary library) {
        return palette(library==null?List.of():library.extra);
    }
    static BlockState[] palette(List<String> extra) {
        int count=ForestBlocks.count(), size=count+extra.size();
        var states=new BlockState[size*8];
        for(int i=0;i<size;i++) {
            BlockState s;
            try {
                s=i<count?baseState(i):BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK,
                        extra.get(i-count),false).blockState();
            } catch(com.mojang.brigadier.exceptions.CommandSyntaxException e) { throw new IllegalStateException(e); }
            if(s.is(Blocks.CHEST)) s=RewardChest.BLOCK.get().defaultBlockState();
            for(int k=0;k<8;k++) states[i*8+k]=(k<4?s:s.mirror(Mirror.FRONT_BACK)).rotate(Rotation.values()[k%4]);
        }
        return states;
    }
    static void winterize(BlockState[] palette,int nativeExtra,boolean hasWinterPalette) {
        int end=(ForestBlocks.count()+nativeExtra)*8-(hasWinterPalette?WinterBiomes.COUNT*8:0);
        for(int i=0;i<end;i++) {
            BlockState state=palette[i];
            Block block=state.getBlock();
            var id=BuiltInRegistries.BLOCK.getKey(block);
            if(!id.getNamespace().equals("minecraft")) continue;
            if(block==Blocks.WATER) palette[i]=Blocks.PACKED_ICE.defaultBlockState();
            else if(block==Blocks.GRASS_BLOCK || block==Blocks.MOSS_BLOCK)
                palette[i]=Blocks.SNOW_BLOCK.defaultBlockState();
            else if(block instanceof LeavesBlock) palette[i]=Blocks.SPRUCE_LEAVES.withPropertiesOf(state);
            else {
                String wood=id.getPath().replaceFirst("^(stripped_)?(dark_oak|pale_oak|oak|birch|cherry|mangrove|jungle|acacia)_","$1spruce_");
                if(!wood.equals(id.getPath())) palette[i]=BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(wood))
                        .map(spruce->spruce.withPropertiesOf(state)).orElse(state);
            }
        }
    }

    private static final Map<ResourceManager,Map<String,ForestLibrary>> STAGES=new WeakHashMap<>();

    static ForestLibrary stage(ServerLevel level,String theme) {
        if(!Set.of("snow_mirror","deep_mine","cursed_forest").contains(theme)) return load(level);
        var manager=level.getServer().getResourceManager();
        return STAGES.computeIfAbsent(manager,m->new HashMap<>()).computeIfAbsent(theme,t->{
            ForestLibrary base=switch(t) {
                case "snow_mirror" -> SnowMirror.library(load(level));
                case "cursed_forest" -> CursedForest.library();
                default -> null;
            };
            return new ForestTemplates(level).overlay(manager,t,base);
        });
    }

    // Manifests merge by pool, in pack order. Replacing just one schematic needs no manifest.
    private ForestLibrary overlay(ResourceManager manager,String theme,ForestLibrary base) {
        root=TemplateFiles.root(theme);
        boolean mine=base==null;
        var pools=new LinkedHashMap<String,Pool>();
        if(!mine) pools.putAll(base.pools);
        extra.addAll(mine?MineLayout.materials():base.extra);
        int nativeExtra=extra.size();
        var original=palette(extra);
        for(int i=ForestBlocks.count();i<original.length/8;i++) ids.putIfAbsent(original[i*8],i);
        for(var res:manager.getResourceStack(resource("library.json"))) {
            try(var reader=res.openAsReader()) {
                var cfg=JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("pools");
                for(var e:cfg.entrySet()) {
                    String key=e.getKey();
                    try {
                        if(mine ? !MineJigsaw.POOLS.contains(key) : !pools.containsKey(key))
                            throw new IOException("Unknown pool");
                        var list=e.getValue().getAsJsonArray();
                        if(list.isEmpty() || list.size()>256) throw new IOException("Invalid pool size");
                        var parts=new ArrayList<Piece>();
                        for(var element:list) parts.add(stageEntry(manager,element.getAsJsonObject(),key,mine));
                        var prev=pools.get(key);
                        pools.put(key,prev==null?new Pool(1,1,false,false,parts)
                                :new Pool(prev.density(),prev.spacing(),prev.rotate(),prev.mirror(),parts));
                    } catch(Exception failure) {
                        com.mojang.logging.LogUtils.getLogger().warn("Invalid pool {}/{} in {}, retaining previous pool",theme,key,res.sourcePackId(),failure);
                    }
                }
            } catch(Exception failure) {
                com.mojang.logging.LogUtils.getLogger().warn("Invalid {} manifest in {}",theme,res.sourcePackId(),failure);
            }
        }
        if(mine && !pools.keySet().containsAll(MineJigsaw.POOLS)) {
            var missing=new TreeSet<>(MineJigsaw.POOLS);
            missing.removeAll(pools.keySet());
            throw new IllegalStateException("Missing mine pools "+missing);
        }
        return new ForestLibrary(extra,pools,nativeExtra);
    }

    private Piece stageEntry(ResourceManager manager,JsonObject entry,String key,boolean mine) throws IOException {
        String file=entry.get("file").getAsString();
        int weight=entry.has("weight")?entry.get("weight").getAsInt():1;
        if(weight<1 || weight>1000000 || file.contains("..")) throw new IOException("Invalid entry "+file);
        for(var res:TemplateFiles.sources(level,manager,resource(file+".schem"))) {
            int previous=extra.size();
            try(var stream=res.open()) {
                var room=SpongeRoom.readStage(stream,level.registryAccess().lookupOrThrow(Registries.BLOCK));
                boolean scatter=key.startsWith("trees/") || key.startsWith("props/");
                var piece=piece(room,entry,weight,!scatter,true);
                if(mine) MineJigsaw.validate(key,piece,extra);
                else validateSurface(key,piece);
                return piece;
            } catch(Exception failure) {
                ids.values().removeIf(id->id>=ForestBlocks.count()+previous);
                extra.subList(previous,extra.size()).clear();
                com.mojang.logging.LogUtils.getLogger().warn("Invalid {}{} in {}, trying lower pack",root,file,res.sourcePackId(),failure);
            }
        }
        throw new IOException("Cannot load "+file);
    }

    static void invalidate(ServerLevel level) {
        var manager=level.getServer().getResourceManager();
        CACHE.remove(manager);
        STAGES.remove(manager);
    }

    static void validate(ServerLevel level,TemplateFiles.Entry entry,SpongeRoom room) throws IOException {
        var loader=new ForestTemplates(level);
        var piece=loader.piece(room,entry.config(),1,!entry.scatter(),!entry.forest());
        if(entry.theme().equals("deep_mine")) MineJigsaw.validate(entry.pool(),piece,loader.extra);
        else if(!entry.forest()) loader.validateSurface(entry.pool(),piece);
    }

    private void validateSurface(String key,Piece piece) throws IOException {
        int radius=switch(key) {
            case "academy" -> 26;
            case "glacier_arch" -> 14;
            case CursedForest.GATE -> 13;
            case CursedForest.BRAZIER -> 0;
            case CursedForest.GRAVES -> 3;
            case CursedForest.ALTAR -> 8;
            default -> key.contains("/")?15:8;
        };
        for(var c:piece.columns()) {
            if(Math.max(Math.abs(c.x()),Math.abs(c.z()))>radius || c.bottom()<(key.contains("/")?0:-4)
                    || piece.height()>48) throw new IOException("Outside "+key+" footprint");
            for(int id:c.states()) if(id>=ForestBlocks.count() && extra.get(id-ForestBlocks.count()).startsWith("minecraft:jigsaw"))
                throw new IOException("Jigsaw outside rail piece");
        }
    }
    private Identifier resource(String path) { return Identifier.fromNamespaceAndPath("endless",root+path); }

    static ForestLibrary load(ServerLevel level) {
        var manager=level.getServer().getResourceManager();
        return CACHE.computeIfAbsent(manager,m->{
            for(var res:m.getResourceStack(id("library.json")).reversed()) {
                try(var reader=res.openAsReader()) {
                    return new ForestTemplates(level).compile(m,JsonParser.parseReader(reader).getAsJsonObject());
                } catch(Exception e) {
                    com.mojang.logging.LogUtils.getLogger().warn("Invalid forest library in {}",res.sourcePackId(),e);
                }
            }
            throw new IllegalStateException("Missing or invalid forest_features/library.json");
        });
    }
    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("endless",ROOT+path); }

    private ForestLibrary compile(ResourceManager manager,JsonObject json) throws IOException {
        var pools=new LinkedHashMap<String,Pool>();
        for(var biome:Habitat.values()) {
            String name=biome.name().toLowerCase(Locale.ROOT);
            var group=json.getAsJsonObject("biomes").getAsJsonObject(name);
            for(String type:List.of("trees","props")) {
                var cfg=group.getAsJsonObject(type);
                var entries=entries(manager,cfg.getAsJsonArray("entries"),false);
                pools.put(type+"/"+name,new Pool(cfg.get("density").getAsDouble(),cfg.get("spacing").getAsInt(),
                        cfg.get("rotate").getAsBoolean(),cfg.get("mirror").getAsBoolean(),entries));
            }
        }
        var sites=json.getAsJsonObject("sites");
        var keys=new LinkedHashSet<>(List.of("cabin","storehouse","ruin","trader","spring","rest"));
        for(var feature:Feature.values()) if(feature!=Feature.BASIC) keys.add(feature.name().toLowerCase(Locale.ROOT));
        for(String key:keys) pools.put(key,new Pool(1,1,false,false,entries(manager,sites.getAsJsonArray(key),true)));
        return new ForestLibrary(extra,pools);
    }
    private List<Piece> entries(ResourceManager manager,JsonArray list,boolean site) throws IOException {
        var entries=new ArrayList<Piece>();
        for(var value:list) {
            var entry=value.getAsJsonObject();
            String file=entry.get("file").getAsString();
            int weight=entry.get("weight").getAsInt();
            if(weight<1 || weight>1000000 || file.contains("..")) throw new IOException("Invalid entry "+file);
            if(files.containsKey(file)) {
                entries.add(piece(files.get(file),entry,weight,site));
                continue;
            }
            Exception problem=null;
            for(var res:TemplateFiles.sources(level,manager,id(file+".schem"))) {
                try {
                    SpongeRoom room;
                    try(var stream=res.open()) {
                        room=SpongeRoom.readFeature(stream,level.registryAccess().lookupOrThrow(Registries.BLOCK));
                    }
                    entries.add(piece(room,entry,weight,site));
                    files.put(file,room);
                    problem=null;
                    break;
                } catch(Exception ex) {
                    problem=ex;
                    com.mojang.logging.LogUtils.getLogger().warn("Invalid forest schematic {} in {}",file,res.sourcePackId(),ex);
                }
            }
            if(problem!=null || !files.containsKey(file)) throw new IOException("Cannot load "+file,problem);
        }
        return entries;
    }
    private Piece piece(SpongeRoom room,JsonObject entry,int weight,boolean site) throws IOException {
        return piece(room,entry,weight,site,false);
    }

    private Piece piece(SpongeRoom room,JsonObject entry,int weight,boolean site,boolean stage) throws IOException {
        int ax=room.width()/2,az=room.length()/2,ay=0;
        if(entry.has("anchor")) {
            var a=entry.getAsJsonArray("anchor");
            ax=a.get(0).getAsInt(); ay=a.get(1).getAsInt(); az=a.get(2).getAsInt();
        }
        if(ax<0 || ax>=room.width() || az<0 || az>=room.length() || ay<0 || ay>=room.height())
            throw new IOException("Invalid anchor");
        int top=0;
        var columns=new ArrayList<Column>();
        for(int z=0;z<room.length();z++) for(int x=0;x<room.width();x++) {
            int[] cells=new int[room.height()];
            int low=cells.length,high=-1;
            for(int y=0;y<cells.length;y++) {
                var state=room.stateAt(x,y,z);
                if(state.isAir() || state.is(Blocks.CHEST)) continue;
                if(state.getBlock() instanceof LeavesBlock) state=state.setValue(LeavesBlock.PERSISTENT,true);
                if(state.is(Blocks.STRUCTURE_VOID)) {
                    if(!site) continue;
                    cells[y]=-1;
                } else {
                    if(state.is(RewardChest.BLOCK.get())) throw new IOException("Reserved reward chest");
                    cells[y]=ids.computeIfAbsent(state,s->{
                        extra.add(BlockStateParser.serialize(s));
                        return ForestBlocks.count()+extra.size()-1;
                    });
                    if(cells[y]>32767) throw new IOException("Too many block states");
                }
                low=Math.min(low,y); high=y;
            }
            if(high<0) continue;
            if(!stage && site && (Math.abs(x-ax)>8 || Math.abs(z-az)>8 || low-ay< -4))
                throw new IOException("Site outside its reserved footprint");
            columns.add(new Column(x-ax,z-az,low-ay,Arrays.copyOfRange(cells,low,high+1)));
            top=Math.max(top,high-ay+1);
        }
        if(columns.isEmpty() || top==0) throw new IOException("Empty schematic above anchor");
        return new Piece(weight,top,List.copyOf(columns));
    }
}
