package dev.endless.world;

import java.util.*;
import java.util.function.IntUnaryOperator;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestLibrary.*;
import static dev.endless.world.ForestBlocks.hash;

/** Snow Realm's second terrain revision. The extra pools are stored with the encounter. */
final class WinterBiomes {
    static final String ARCH="glacier_arch";
    enum Region {
        TAIGA(Habitat.PINE), RIME(Habitat.BIRCH), BLOSSOM(Habitat.MEADOW),
        TUNDRA(Habitat.RIDGE), CLIFF(Habitat.RIDGE), SHORE(Habitat.RIDGE), SEA_ICE(Habitat.RIDGE);
        final Habitat trees;
        Region(Habitat trees) { this.trees=trees; }
    }
    enum Material {
        RIME("pale_oak_leaves[persistent=true]"), BLOOM("cherry_leaves[persistent=true]"),
        TRUNK("stripped_pale_oak_wood"), GLASS("cyan_stained_glass"), DEPTH("blue_terracotta"),
        STONE("andesite"), SHALE("deepslate"), DRIFT("snow[layers=3]"), RED("poppy"),
        LILAC("purple_stained_glass"), FROST("white_stained_glass");
        final String state;
        Material(String state) { this.state="minecraft:"+state; }
    }
    static final int COUNT=Material.values().length;
    final Region[] region=new Region[SIZE*SIZE];
    private final int offset;
    int id(Material m) { return offset+m.ordinal(); }

    WinterBiomes(ForestMap m) {
        offset=ForestBlocks.count()+m.library.nativeExtra-COUNT;
        for(int p=0;p<region.length;p++) {
            int x=x(p),z=z(p);
            if(m.water(p)) { region[p]=Region.SEA_ICE; continue; }
            double patch=m.noise(x,z,21,206);
            double snowline=m.height(p)+3*patch;
            if(snowline>=26) region[p]=Region.CLIFF;
            else if(m.shore(p)<7+3*patch) region[p]=Region.SHORE;
            else if(snowline>=22) region[p]=Region.TUNDRA;
            else {
                // Broad stands with ragged boundaries, independent of the POI random stream.
                double wind=m.fbm(x,z,68,211)+.16*patch;
                region[p]=wind<-.36?Region.BLOSSOM:wind>.29?Region.RIME:Region.TAIGA;
            }
        }
    }

    // Recolour the existing authored schematics once. No tree is built branch-by-branch at runtime.
    static void compile(List<String> extra,Map<String,Pool> pools,int snow) {
        int offset=ForestBlocks.count()+extra.size();
        for(Material m:Material.values()) extra.add(m.state);
        int white=offset+Material.RIME.ordinal(),pink=offset+Material.BLOOM.ordinal();
        int trunk=offset+Material.TRUNK.ordinal();
        for(String type:List.of("trees/","props/")) {
            transform(pools,type+"birch",id->switch(id) {
                case 63 -> white;
                case 64,66 -> trunk;
                case 65 -> white;
                case 94 -> 0;
                default -> id;
            });
            transform(pools,type+"meadow",id->switch(id) {
                case 60,61 -> pink;
                case 94 -> 0;
                default -> id;
            });
            transform(pools,type+"ridge",id->id==63?white:id);
        }
        pools.put(ARCH,new Pool(1,1,true,true,List.of(arch(snow,0),arch(snow,1))));
    }

    private static void transform(Map<String,Pool> pools,String name,IntUnaryOperator remap) {
        var pool=pools.get(name);
        var pieces=new ArrayList<Piece>();
        for(Piece piece:pool.entries()) {
            var cols=new ArrayList<Column>();
            for(Column c:piece.columns()) {
                int[] states=c.states().clone();
                for(int k=0;k<states.length;k++) states[k]=remap.applyAsInt(states[k]);
                cols.add(new Column(c.x(),c.z(),c.bottom(),states));
            }
            pieces.add(new Piece(piece.weight(),piece.height(),List.copyOf(cols)));
        }
        pools.put(name,new Pool(pool.density(),pool.spacing(),pool.rotate(),pool.mirror(),pieces));
    }

    private static Piece arch(int snow,int style) {
        var columns=new ArrayList<Column>();
        // A narrow saddle links two fluted buttresses. Taper the seaward faces to the ice sheet.
        for(int x=-12;x<=12;x++) for(int z=-6;z<=6;z++) {
            int bits=hash(0x6824L+style,x,z),u=style==0?x:-x;
            int a=Math.abs(u),b=Math.abs(z);
            double left=Math.hypot((u+8)*.94,z-1),right=Math.hypot((u-8)*.96,z+1);
            double rim=Math.min(left,right);
            boolean span=a<=7 && Math.abs(z+u*.17)<=2.4;
            if(!span && rim>5.15) continue;
            int base=span && a<7?9-a*a/6:0;
            if(!span && a<6 && rim>3.5) continue;
            double crown=left<right?18-left*3.3:14-right*2.7;
            double saddle=13.2-1.2*Math.abs(z+u*.17)+.5*Math.cos(u);
            int top=(int)Math.round(Math.max(span?saddle:1,crown)+.55*(bits%3-1));
            if(span && b>=1 && base>4 && bits%4==0) base-=1+(bits>>6)%3;
            if(top<=base) continue;
            int[] states=new int[top-base+1];
            for(int h=base;h<=top;h++) {
                double stripe=h+.42*u+.3*z;
                int block=h<=2 || h==base || stripe>6 && stripe<7.5?snow+2:snow+1;
                if(h==top && (bits%5!=1 || top<6)) block=snow;
                if(h==base && base>2 && bits%3==0) block=snow+5;
                if(h==5 && rim<1.6) block=32;
                states[h-base]=block;
            }
            columns.add(new Column(x,z,base,states));
        }
        return new Piece(1,21,List.copyOf(columns));
    }

    List<ForestLayout.Placement> arches(ForestMap m,BitSet reserved) {
        var out=new ArrayList<ForestLayout.Placement>();
        var pool=m.library.pools.get(ARCH);
        for(int z=36;z<SIZE-32;z+=76) for(int x=36;x<SIZE-32;x+=76) {
            int bits=hash(m.seed^0x933baL,x,z);
            int cx=x+bits%31-15,cz=z+(bits>>6)%31-15,p=index(cx,cz);
            if(m.shore(p)>-19 || bits%5==0) continue;
            boolean free=true;
            for(int v=-14;v<=14 && free;v++) for(int u=-14;u<=14;u++) {
                int q=p+u+v*SIZE;
                if(!m.water(q) || m.road(q)!=0 || reserved.get(q)) { free=false; break; }
            }
            if(!free) continue;
            for(int v=-12;v<=12;v++) {
                int half=(int)Math.sqrt(169-v*v);
                reserved.set(p+v*SIZE-half,p+v*SIZE+half+1);
            }
            out.add(new ForestLayout.Placement(pool.pick(bits),p,SEA,(bits>>12)&3,true));
        }
        return out;
    }
}
