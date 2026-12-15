package dev.endless.world;

import com.google.gson.Gson;
import dev.endless.housing.SpongeRoom;
import dev.endless.ui.UiText;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.phys.Vec3;
import static dev.endless.world.StudioSchematic.FLAGS;
import static dev.endless.world.TemplateFiles.THEMES;

/** Four quadrants around a common crossroads. Persist addresses so pack order changes never move a draft. */
final class StudioPlots {
    private static final int Y=64;
    private static final Block[] RIMS={Blocks.PRISMARINE_BRICKS,Blocks.PACKED_ICE_BRICKS,
            Blocks.CUT_RED_SANDSTONE,Blocks.PURPUR_BLOCK};
    record Lot(String name,int u,int v,int width,int length) {
        int span() { return Math.max(9,width)+8; }
        int depth() { return Math.max(5,length)+10; }
        int group() { return THEMES.indexOf(name.split("/",2)[0]); }
        BlockPos origin() {
            int x=u+4+(span()-8-width)/2;
            int z=v+5+(depth()-10-length)/2;
            return new BlockPos(group()%2==0?-x-width:x,Y,group()<2?-z-length:z);
        }
    }
    record Plot(TemplateFiles.Entry entry,Lot lot,int number) {
        private static Component text(String key) {
            return Component.translatableWithFallback("endless.studio."+key,key);
        }
        Component title() {
            var label=Component.literal("%03d  ".formatted(number));
            String file=entry.file();
            String suffix=file.replaceFirst("^.*?(?=_[0-9]+$)","");
            if(!suffix.startsWith("_")) suffix="";
            String key=file.substring(0,file.length()-suffix.length());
            if(entry.scatter()) {
                String type=key.substring(key.lastIndexOf('/')+1);
                String biome=entry.pool().split("/")[1];
                if(key.startsWith("props/")) type="prop";
                if(key.startsWith("trees/")) type="tree";
                label.append(text(biome)).append(" ").append(text(type));
            } else {
                key=key.replaceFirst("^sites/","").replace('/','.');
                if(Set.of("cabin","storehouse","ruin","camp","spring","rest","trader","treasure").contains(key))
                    label.append(Component.translatable("endless.map."+key));
                else label.append(text(key));
            }
            if(!suffix.isEmpty()) label.append(" "+suffix.substring(1));
            return label;
        }
        int distance(BlockPos pos) {
            var start=lot.origin();
            int dx=pos.getX()-start.getX(), dz=pos.getZ()-start.getZ();
            return Math.max(Math.max(-dx,dx-lot.width+1),Math.max(-dz,dz-lot.length+1));
        }
        BlockPos marker() { return lot.origin().offset(-1,-2,-1); }
        boolean isLabel(BlockPos pos) { return pos.equals(lot.origin().offset(lot.width/2,0,lot.length+1)); }
        boolean built(ServerLevel level) { return level.getBlockState(marker()).is(Blocks.LODESTONE); }
        void build(ServerLevel level,boolean reset) throws IOException {
            if(!reset && built(level)) return;
            var room=entry.read(level);
            if(room.width()!=lot.width || room.length()!=lot.length) throw new IOException("Plot size changed: "+entry.name());
            var min=lot.origin();
            StudioSchematic.place(level,min,room,reset);
            int w=lot.width,l=lot.length;
            var anchor=entry.config().getAsJsonArray("anchor");
            int ax=anchor==null?w/2:anchor.get(0).getAsInt();
            int az=anchor==null?l/2:anchor.get(2).getAsInt();
            for(int x=-1;x<=w;x++) for(int z=-1;z<=l;z++) {
                boolean endX=x==-1 || x==w,endZ=z==-1 || z==l;
                Block tile=endX && endZ?Blocks.SEA_LANTERN:endX || endZ?RIMS[lot.group()]:
                        x==ax && z==az?Blocks.GOLD_BLOCK:Blocks.SMOOTH_STONE;
                level.setBlock(min.offset(x,-1,z),tile.defaultBlockState(),FLAGS);
            }
            var signPos=min.offset(w/2,0,l+1);
            level.setBlock(signPos.below(),Blocks.POLISHED_ANDESITE.defaultBlockState(),FLAGS);
            level.setBlock(signPos,Blocks.DARK_OAK_SIGN.defaultBlockState(),FLAGS);
            if(level.getBlockEntity(signPos) instanceof SignBlockEntity sign) {
                var name=entry.file();
                var split=name.lastIndexOf('/');
                var text=SignText.EMPTY.asMutable()
                        .setLine(0,Component.literal("#%03d ".formatted(number)).append(UiText.stageTheme(entry.theme())))
                        .setLine(1,Component.literal(split<0?"":name.substring(0,split)))
                        .setLine(2,Component.literal(name.substring(split+1)))
                        .setLine(3,Component.literal(w+" × "+room.height()+" × "+l))
                        .setColor(net.minecraft.world.item.DyeColor.WHITE).setTextGlowing(true).asImmutable();
                sign.setText(text,SignTextSlot.FRONT);
                sign.setText(text,SignTextSlot.BACK);
                sign.setWaxed(true);
            }
            level.setBlock(marker(),Blocks.LODESTONE.defaultBlockState(),FLAGS);
        }
        Vec3 viewpoint() {
            var min=lot.origin();
            return new Vec3(min.getX()+lot.width*.5,Y+Math.min(13,3+lot.length*.28),min.getZ()+lot.length+4.5);
        }
        void save(ServerLevel level) throws IOException {
            if(!built(level)) throw new IOException("Missing plot");
            var original=entry.read(level);
            if(original.width()!=lot.width || original.length()!=lot.length) throw new IOException("Plot size changed");
            // Don't silently truncate a roof or wall crossing the colored outline.
            var min=lot.origin();
            for(int x=-1;x<=lot.width;x++) for(int z=-1;z<=lot.length;z++) {
                if(x!=-1 && x!=lot.width && z!=-1 && z!=lot.length) continue;
                var edge=min.offset(x,0,z);
                var top=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,edge);
                if(top.getY()>Y) throw new UiText.Failure("studio_bounds",top.below().toShortString());
            }
            var bytes=StudioSchematic.capture(level,lot.origin(),lot.width,original.height(),lot.length,entry.forest()?32:96);
            TemplateFiles.save(level,entry,bytes);
        }
    }

    final Map<String,Plot> plots=new LinkedHashMap<>();
    private final Deque<Plot> pending=new ArrayDeque<>();

    StudioPlots(ServerLevel level) throws IOException {
        var path=TemplateFiles.directory(level).resolve("studio.json");
        var gson=new Gson();
        var lots=new LinkedHashMap<String,Lot>();
        if(Files.exists(path)) for(var lot:gson.fromJson(Files.readString(path),Lot[].class)) lots.put(lot.name,lot);
        int oldSize=lots.size();
        for(var entry:TemplateFiles.catalog(level)) {
            var lot=lots.get(entry.name());
            if(lot==null) {
                SpongeRoom room=entry.read(level);
                int group=THEMES.indexOf(entry.theme()),u=4,v=4,next=4;
                for(var last:lots.values()) if(last.group()==group) {
                    u=last.u+last.span();
                    v=last.v;
                    next=Math.max(next,last.v+last.depth());
                }
                if(u+Math.max(9,room.width())+8>216) {u=4;v=next;}
                lot=new Lot(entry.name(),u,v,room.width(),room.length());
                lots.put(entry.name(),lot);
            }
            var plot=new Plot(entry,lot,plots.size()+1);
            plots.put(entry.name(),plot);
            pending.add(plot);
        }
        if(plots.isEmpty()) throw new IOException("Empty catalog");
        if(lots.size()!=oldSize) TemplateFiles.replace(path,gson.toJson(lots.values()).getBytes(StandardCharsets.UTF_8));
    }

    Plot near(BlockPos pos) {
        Plot best=null;
        for(var plot:plots.values()) {
            int d=plot.distance(pos);
            if(d<=5 && (best==null || d<best.distance(pos))) best=plot;
        }
        return best;
    }

    void tick(ServerLevel level) {
        // Never synchronously load all 214 plots on login. A direct jump builds its destination immediately.
        long start=System.nanoTime();
        for(int i=0;i<3 && !pending.isEmpty();i++) {
            var plot=pending.removeFirst();
            try { plot.build(level,false); }
            catch(IOException | RuntimeException error) {
                com.mojang.logging.LogUtils.getLogger().error("Cannot display {}",plot.entry.name(),error);
            }
            if(System.nanoTime()-start>5_000_000) break;
        }
    }
}
