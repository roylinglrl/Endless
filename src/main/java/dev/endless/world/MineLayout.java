package dev.endless.world;

import java.util.*;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestBlocks.hash;
import static dev.endless.world.MinePlan.*;

/** Only exposed rock and the occupied tiles are emitted, never a solid 640 x 640 x 94 volume. */
final class MineLayout {
    private static final int SIDE=SIZE/16;
    private static final int STONE=1,GRAVEL=5,PLANK=7,OAK=8,LOG=12,
            OAK_PLANK=22,LAMP=26,BRICK=30,SEA_LIGHT=32,FIRE=33,CHEST=36,WEB_LIGHT=80,
            TUFF=74,BASALT=75,SHROOM=48,DEEP=103;
    private static final List<String> EXTRA=new ArrayList<>();
    private static int state(String id) {
        int n=ForestBlocks.count()+EXTRA.size();
        EXTRA.add("minecraft:"+id);
        return n;
    }
    private static final int RAIL=state("rail[shape=north_south]"),CROSS=state("rail[shape=east_west]"),
            BEAM_X=state("oak_log[axis=x]"),BEAM_Z=state("oak_log[axis=z]"),
            FENCE=state("oak_fence"),FENCE_X=state("oak_fence[east=true,west=true]"),
            FENCE_Z=state("oak_fence[north=true,south=true]"),WEB=state("cobweb"),
            CHAIN=state("iron_chain[axis=y]"),BARS=state("iron_bars[north=true,south=true,east=true,west=true]"),
            COAL=state("coal_ore"),COPPER=state("copper_ore"),IRON=state("iron_ore"),
            GOLD=state("deepslate_gold_ore"),RED=state("deepslate_redstone_ore[lit=true]"),
            ANDESITE=state("andesite"),DRIP=state("dripstone_block"),GLOW=state("light[level=13]"),
            HANG=state("lantern[hanging=true]"),WATER=state("water[level=8]"),
            SLAB=state("spruce_slab"),RIM=state("polished_deepslate"),CRATE=state("barrel[facing=up]"),
            GRATE=state("waxed_exposed_copper_grate"),MOSS=state("moss_block"),
            CART=state("cauldron"),LADDER=state("ladder[facing=south]"),
            TIP=state("pointed_dripstone[vertical_direction=down,thickness=tip]"),
            UP_N=state("rail[shape=ascending_north]"),UP_S=state("rail[shape=ascending_south]"),
            STEP_N=state("stone_brick_stairs[facing=north]"),STEP_S=state("stone_brick_stairs[facing=south]");
    private static final int TURN_NE=state("rail[shape=north_east]"),TURN_NW=state("rail[shape=north_west]"),
            TURN_SE=state("rail[shape=south_east]"),TURN_SW=state("rail[shape=south_west]"),
            CRYSTAL=state("amethyst_block"),SPAR=state("calcite"),GLOWSTONE=state("glowstone");
    static List<String> materials() { return List.copyOf(EXTRA); }
    private final MinePlan plan;
    private final ForestMap map;
    private final BitSet occupied=new BitSet(SIDE*SIDE);
    private record Block(int slot,int id) {}
    private final List<List<Block>> stamps=new ArrayList<>();
    MineLayout(MinePlan plan) {
        this.plan=plan;
        map=plan.map;
        for(int i=0;i<SIDE*SIDE;i++) stamps.add(new ArrayList<>());
        for(int p=0;p<plan.roof.length;p++) if(plan.roof[p]!=0) {
            int x=x(p),z=z(p);
            occupied.set(tile(x,z));
            if(x%16==0) occupied.set(tile(x-1,z));
            if(x%16==15) occupied.set(tile(x+1,z));
            if(z%16==0) occupied.set(tile(x,z-1));
            if(z%16==15) occupied.set(tile(x,z+1));
        }
        if(map.library!=null) for(var placement:new MineJigsaw(plan).placements) stamp(placement,true);
        for(var h:plan.halls) {
            if(map.library!=null) { modularHall(h); continue; }
            if(h.great()) gallery(h);
            if(h.pit()) {
                portal(h.x(),h.z()+44);
                upperDrift(h);
                siding(h.x()-9,h.z()+10);
                headframe(h.x()+16,h.z()+9);
                cascade(h.x()-19,h.z()+(plan.levels==null?28:22));
            }
            if(h.great() && !h.pit()) {
                headframe(h.x()+21,h.z()-8);
                headframe(h.x()-21,h.z()-8);
            }
        }
        if(plan.levels!=null) shoreDrifts();
        for(Point pt:plan.points) {
            if(map.library==null) station(pt); else modularStation(pt);
        }
        if(map.library!=null) for(var camp:plan.camps) for(var g:camp.guards()) {
            int p=g.pos(),y=plan.walk(p);
            post(x(p),z(p),y+1,y+3,0);
        }
        for(int p:plan.secrets) {
            put(x(p),plan.walk(p)+1,z(p),CHEST);
            put(x(p),plan.walk(p)+2,z(p),0);
        }
    }

    private void piece(String key,int x,int y,int z) {
        var picked=map.library.pools.get(key).pick(hash(map.seed,x,z));
        stamp(new ForestLayout.Placement(picked,index(x,z),y,0,true),false);
    }
    private void stamp(ForestLayout.Placement place,boolean rail) {
        for(var col:place.piece().columns()) {
            int x=place.xAt(col),z=place.zAt(col);
            int p=index(x,z);
            for(int j=0;j<col.states().length;j++) {
                int id=col.states()[j],y=place.base()+col.bottom()+j;
                if(id==0 || MineJigsaw.marker(id,map.library.extra)) continue;
                // Clip the shell to the excavated cross section. The route owns
                // the rail states, the player's headroom and the bridge piers.
                if(rail && plan.roof[place.center()]<=place.base()+6 && plan.roof[p]>plan.walk(p)+6
                        && y>plan.walk(p) && y<=plan.walk(p)+3) continue;
                if(rail && (plan.lane[p]!=2 || y>=plan.roof[p] || y<plan.walk(p)
                        || plan.axis[p]!=0 && (id<0 || y>plan.walk(p)) && y<=plan.walk(p)+3)) continue;
                write(x,y,z,id<0?0:id*8+place.transform());
            }
        }
    }
    private void walkway(String key,int[] data,int i,int y,int turn,int roll) {
        var part=map.library.pools.get(key).pick(roll);
        for(var c:part.columns()) for(int j=0;j<c.states().length;j++) {
            int id=c.states()[j];
            if(id!=0) data[i+256*(y+j+c.bottom())]=id<0?0:id*8+turn;
        }
    }
    private void modularHall(MinePlan.Hall h) {
        int x=h.x(),z=h.z();
        if(h.great()) piece(h.pit()?"gallery":"end_gallery",x,TRACK,z-20);
        if(h.pit()) {
            piece("portal",x,TRACK,z+44);
            // Support the hidden drift down to the actual cavern floor.
            for(int k=24;k<=56;k+=6) for(int d:new int[]{-2,2}) {
                int u=x-19+d,v=z-k;
                post(u,v,plan.floor[index(u,v)],TRACK+9,LOG);
            }
            piece("upper_drift",x-19,TRACK+10,z-19);
            piece("siding",x-9,TRACK,z+10);
            piece("headframe",x+16,TRACK,z+9);
            cascade(x-19,z+22);
        } else if(h.great()) {
            piece("headframe",x+21,TRACK,z-8);
            piece("headframe",x-21,TRACK,z-8);
        }
    }

    private void modularStation(Point pt) {
        if(pt.kind()==Kind.TRAIL) return;
        int p=pt.pos(),x=x(p),z=z(p),base=plan.walk(p);
        piece("sites/"+pt.kind().name().toLowerCase(Locale.ROOT),x,base,z);
        if(pt.kind()==Kind.CAMP || pt.hasLoot()) {
            put(x,base+1,z,CHEST);
            put(x,base+2,z,0);
        } else if(pt.kind()==Kind.REST) put(x,base+1,z,FIRE);
        else if(pt.kind()==Kind.SPRING) put(x,base+1,z,SEA_LIGHT);
        else if(pt.kind()==Kind.TRADER) post(x,z,base+1,base+2,0);
    }

    private static int tile(int x,int z) { return (z>>4)*SIDE+(x>>4); }
    boolean occupied(int tile) { return occupied.get(tile); }
    private void put(int x,int y,int z,int id) {
        write(x,y,z,id*8);
    }
    private void write(int x,int y,int z,int id) {
        int t=tile(x,z);
        occupied.set(t);
        stamps.get(t).add(new Block(y*256+(z&15)*16+(x&15),id));
    }
    private void post(int x,int z,int bottom,int top,int material) {
        for(int y=bottom;y<=top;y++) put(x,y,z,material);
    }

    void build(int tile,int[] data) {
        Arrays.fill(data,0);
        int left=tile%SIDE*16,north=tile/SIDE*16;
        for(int i=0;i<256;i++) {
            int x=left+i%16,z=north+i/16,p=index(x,z);
            int floor=plan.floor[p],roof=plan.roof[p];
            // The plan has a solid outer margin. A one-column halo seals seams on all four sides.
            int low=roof==0?HEIGHT:floor,high=roof;
            if(x==0 || x==SIZE-1 || z==0 || z==SIZE-1) continue;
            for(int d:NEIGHBORS) if(plan.roof[p+d]!=0) {
                low=Math.min(low,plan.floor[p+d]);
                high=Math.max(high,plan.roof[p+d]);
            }
            if(high==0) continue;
            int roll=hash(map.seed,x,z);
            if(roof==0) {
                for(int y=low;y<=high;y++) set(data,i,y,rock(x,y,z,roll));
                continue;
            }
            // Bedrock under every floor also supports gravity blocks across chunk updates.
            for(int y=low-1;y<=floor;y++) set(data,i,y,rock(x,y,z,roll));
            for(int y=roof;y<=high;y++) set(data,i,y,rock(x,y,z,roll));
            if(plan.open && plan.lane[p]==1) trail(data,i,p,x,z,floor,roof,roll);
            else if(plan.lane[p]!=0) track(data,i,p,x,z,roll);
            else if(plan.open && plan.room[p]==0) grotto(data,i,x,z,floor,roof,roll);
            else if(plan.room[p]!=0) cavern(data,i,p,x,z,floor,roof,roll);
        }
        for(var b:stamps.get(tile)) data[b.slot]=b.id;
        if(plan.levels!=null) for(int i=0;i<256;i++) {
            int x=left+(i&15),z=north+(i>>4),p=index(x,z);
            if(plan.levels.upper[p]!=0 || plan.levels.lower.get(p)) layers(data,i,x,z,p);
        }
    }
    // Carve clearance after the rock and gantries have been written. The main rail
    // can occupy the same column as the lower causeway and the upper catwalk.
    private void layers(int[] data,int i,int x,int z,int p) {
        var levels=plan.levels;
        int floor=plan.floor[p],deck=levels.upper[p],roll=hash(map.seed,x,z);
        if(levels.lower.get(p)) {
            var hall=plan.hall(p);
            int offset=Math.abs(x-hall.x()),depth=z-hall.z();
            boolean pier=offset==2 && z%6==0;
            if(!pier) {
                for(int k=1;k<=3;k++) set(data,i,floor+k,0);
                if(offset>=9 && offset<=13 && depth>=16 && depth<=31) {
                    set(data,i,floor,BRICK);
                    set(data,i,floor+1,STEP_N);
                    if(map.library!=null) walkway("walk/step",data,i,floor,0,roll);
                } else if(offset<=13) {
                    if(map.library!=null) walkway(depth==30 || depth==34?"walk/beam":offset%6==0?"walk/grate":"walk/lower",data,i,floor,0,roll);
                    else set(data,i,floor,depth==30 || depth==34?BEAM_X:offset%6==0?GRATE:PLANK);
                } else {
                    set(data,i,floor,roll%7==0?MOSS:roll%3==0?TUFF:DEEP);
                }
                if(offset==13 && depth%5==0 || depth==34 && offset%5==0) {
                    set(data,i,floor+1,RIM);
                    set(data,i,floor+2,SEA_LIGHT);
                } else if(roll%11==0) set(data,i,floor+3,GLOW);
            }
        }
        if(deck==0) return;
        boolean wood=levels.wood.get(p),edge=levels.edge.get(p);
        boolean cross=plan.lane[p]!=0 || plan.bridge.get(p);
        boolean landing=deck<=floor+2;
        int rhythm=Math.floorMod(x+z,8);
        // An apron rises from the rock at each end. Inside the span leave
        // the original walkable volume below the decking open.
        boolean arch=cross || levels.lower.get(p);
        if(!wood && !arch) for(int d:NEIGHBORS) {
            if(plan.lane[p+d]!=0 || plan.lane[p+2*d]!=0) { arch=true; break; }
        }
        int bottom=deck-floor<6 || (!wood && !arch && !edge) ? floor : deck-(wood?1:2+roll%3);
        if(cross) bottom=Math.max(bottom,plan.walk(p)+4);
        for(int y=bottom;y<deck;y++)
            set(data,i,y,wood?(rhythm==0?LOG:BEAM_Z):rock(x,y,z,roll));
        var hall=plan.hall(p);
        boolean span=hall!=null && hall.pit() && z>=hall.z()+31 && Math.abs(x-hall.x())<=30;
        if(wood && edge && rhythm==0 && !cross && !span && deck>floor+4) {
            for(int y=floor+1;y<deck;y++) set(data,i,y,y<floor+3?BRICK:LOG);
        }
        set(data,i,deck,wood?(edge?LOG:PLANK):roll%6==0?MOSS:roll%3==0?ANDESITE:TUFF);
        for(int k=1;k<=4;k++) set(data,i,deck+k,0);
        boolean junction=hall!=null && hall.pit() && z<=hall.z()-19;
        if(wood && map.library!=null) {
            boolean guard=edge && !landing && !junction && !levels.center.get(p);
            boolean chain=guard && span && (x-hall.x())%9==0;
            boolean alongX=levels.edge.get(p-1) || levels.edge.get(p+1);
            walkway(!guard?"walk/deck":chain?"walk/anchor":rhythm==0?"walk/lamp":"walk/edge",data,i,deck,alongX?1:0,roll);
            if(chain) for(int y=deck+2;y<plan.roof[p] && data[i+y*256]==0;y++) set(data,i,y,CHAIN);
            if(!guard && roll%13==0) set(data,i,deck+3,GLOW);
            return;
        }
        if(edge && !landing && !junction && !levels.center.get(p)) {
            if(wood) {
                boolean alongX=levels.edge.get(p-1) || levels.edge.get(p+1);
                set(data,i,deck+1,alongX?FENCE_X:FENCE_Z);
                if(span && (x-hall.x())%9==0) {
                    set(data,i,deck+1,LOG);
                    for(int y=deck+2;y<plan.roof[p] && data[i+y*256]==0;y++) set(data,i,y,CHAIN);
                } else if(rhythm==0) {
                    set(data,i,deck+1,OAK);
                    set(data,i,deck+2,LAMP);
                }
            } else if(roll%8==0) {
                set(data,i,deck+1,MOSS);
                if(roll%3==0) set(data,i,deck+2,SHROOM);
            }
        } else if(roll%13==0) set(data,i,deck+3,GLOW);
    }


    private static final int[] NEIGHBORS={1,-1,SIZE,-SIZE};
    private static void set(int[] data,int i,int y,int id) { data[i+y*256]=id*8; }

    private int rock(int x,int y,int z,int roll) {
        double vein=map.noise(x+y*.76,z-y,5,374)+.38*map.noise(x,z,12,386);
        if(vein>.74 && (roll+y)%4!=0)
            return y<16?GOLD:vein>1?IRON:((x/17+z/13)%2==0?COPPER:COAL);
        if(y<15) return vein<-.53?BASALT:DEEP;
        if(vein<-.58) return TUFF;
        if(vein<-.31) return DEEP;
        if(vein>.41) return ANDESITE;
        return STONE;
    }

    private void track(int[] data,int i,int p,int x,int z,int roll) {
        int deck=plan.walk(p);
        int slope=0;
        if(plan.lane[p]==2 && Math.abs(z-plan.crest)<=9) {
            if(plan.floor[p-SIZE]>deck) slope=-1;
            else if(plan.floor[p+SIZE]>deck) slope=1;
        }
        boolean main=plan.lane[p]==2,ns=main || plan.axis[p]!=EW &&
                (plan.axis[p-1]==NS || plan.axis[p+1]==NS || plan.axis[p-2]==NS || plan.axis[p+2]==NS || plan.axis[p]==NS);
        if(plan.open && main) {
            for(int n=-3;n<=3;n++) if(plan.axis[p+n*SIZE]==EW) { ns=false; break; }
        }
        int along=ns?z:x;
        int offset=0;
        int across=ns?1:SIZE;
        if(plan.axis[p]==0) for(int n=1;n<=3;n++) {
            if(plan.axis[p-n*across]!=0) { offset=n; break; }
            if(plan.axis[p+n*across]!=0) { offset=-n; break; }
        }
        int a=Math.abs(offset);
        boolean tunnel=plan.roof[p]<=deck+6;
        boolean rail=plan.axis[p]!=0 && z>END+9;
        if(plan.bridge.get(p)) {
            set(data,i,deck,along%5==0?(ns?BEAM_X:BEAM_Z):OAK_PLANK);
            if(a==2) {
                set(data,i,deck+1,ns?FENCE_Z:FENCE_X);
                if(along%6==0) {
                    for(int y=plan.floor[p]+1;y<=deck+1;y++) set(data,i,y,y<=9?BRICK:LOG);
                    set(data,i,deck+2,LAMP);
                }
            }
            if(along%6==0) set(data,i,deck-1,ns?BEAM_X:BEAM_Z);
        } else {
            set(data,i,deck,rail?PLANK:roll%8<3?GRAVEL:roll%8<6?ANDESITE:STONE);
            if(tunnel && map.library==null) {
                int cycle=along%5;
                int edge=main?3:2;
                if(a==edge && cycle==0) for(int y=1;y<=4;y++) set(data,i,deck+y,OAK);
                if(cycle==0) {
                    set(data,i,deck+4,ns?BEAM_X:BEAM_Z);
                    for(int y=5;y<plan.roof[p]-deck;y++) set(data,i,deck+y,PLANK);
                    if(a==edge-1) set(data,i,deck+3,PLANK);
                    if(offset==(along%10==0?1:-1) && main) set(data,i,deck+3,HANG);
                    if(!main && offset==0) set(data,i,deck+3,HANG);
                } else if(a==edge) {
                    set(data,i,deck+2,ns?BEAM_Z:BEAM_X);
                    set(data,i,deck+4,ns?BEAM_Z:BEAM_X);
                    if(roll%9==0) set(data,i,deck+3,WEB);
                }
                if(a==edge-1 && roll%19==0 && cycle!=0) set(data,i,deck+3,WEB);
            } else if(!tunnel && a==2 && along%10==0 && plan.axis[p]==0) {
                set(data,i,deck+1,FENCE);
                set(data,i,deck+2,LAMP);
            }
        }
        int shape=plan.axis[p];
        if(!plan.open && shape==(NS|EW)) shape=NS;
        if(rail) set(data,i,deck+1,switch(shape) {
            case NE -> TURN_NE;
            case NW -> TURN_NW;
            case SE -> TURN_SE;
            case SW -> TURN_SW;
            case EW -> CROSS;
            default -> slope<0?UP_N:slope>0?UP_S:RAIL;
        });
        else if(slope!=0 && a==1) set(data,i,deck+1,slope<0?STEP_N:STEP_S);
    }

    // Short runs of timber shoring where a footpath narrows into natural rock.
    // Leave the wider caves and all junctions open.
    private void shoreDrifts() {
        BitSet used=new BitSet();
        for(Link link:plan.links) if(!link.main()) {
            int[] path=link.path();
            for(int k=10;k<path.length-10;k++) {
                int p=path[k];
                if(plan.room[p]!=0 || plan.lane[p]!=1 || used.get(p) || plan.roof[p]-plan.floor[p]>14) continue;
                int dx=x(path[k+4])-x(path[k-4]),dz=z(path[k+4])-z(path[k-4]);
                int across=Math.abs(dx)>Math.abs(dz)?SIZE:1;
                int top=plan.floor[p]+5;
                boolean fits=true;
                for(int a=-4;a<=4;a++) {
                    int q=p+a*across;
                    if(plan.roof[q]<=top || plan.floor[q]>top-4 || plan.room[q]!=0 || plan.lane[q]==2
                            || plan.levels.upper[q]!=0 || Math.abs(a)==4 && plan.lane[q]!=0) {
                        fits=false;
                        break;
                    }
                }
                if(!fits) continue;
                if(map.library!=null) {
                    var piece=map.library.pools.get("shoring").pick(hash(map.seed,x(p),z(p)));
                    stamp(new ForestLayout.Placement(piece,p,top-5,across==1?0:1,true),false);
                    for(int d:new int[]{-4,4}) {
                        int q=p+d*across;
                        post(x(q),z(q),plan.floor[q]+1,top-5,BRICK);
                    }
                } else for(int a=-4;a<=4;a++) {
                    int q=p+a*across,x=x(q),z=z(q);
                    put(x,top,z,across==1?BEAM_X:BEAM_Z);
                    if(Math.abs(a)==4) {
                        post(x,z,plan.floor[q]+1,top-1,LOG);
                        put(x,plan.floor[q]+1,z,BRICK);
                    } else if(Math.abs(a)==3) put(x,top-1,z,PLANK);
                    else if(a==0) put(x,top-1,z,HANG);
                    if(plan.lane[q]==1) put(x,plan.floor[q],z,across==1?BEAM_X:BEAM_Z);
                }
                for(int d=-10;d<=10;d++) used.set(Math.max(0,p+d*SIZE-10),p+d*SIZE+11);
                k+=12+hash(map.seed,x(p),z(p))%11;
            }
        }
    }

    private void trail(int[] data,int i,int p,int x,int z,int y,int roof,int roll) {
        set(data,i,y,roll%9<3?GRAVEL:roll%9<6?ANDESITE:roll%9==6?TUFF:STONE);
        if(x%6==0 && z%6==0) set(data,i,y+3,GLOW);
        if(roof-y>=8 && roll%83==0 && plan.room[p]==0) {
            for(int k=y+5;k<roof;k++) set(data,i,k,CHAIN);
            set(data,i,y+4,HANG);
        }
    }

    private void grotto(int[] data,int i,int x,int z,int y,int roof,int roll) {
        if(x%9==0 && z%9==0) set(data,i,y+3,GLOW);
        double patch=map.noise(x,z,7,551);
        if(patch>.35) set(data,i,y,MOSS);
        if(patch<-.35) {
            set(data,i,y,TUFF);
            if(roll%7==0) set(data,i,y+1,BASALT);
        }
        if(roof-y>11 && roll%31==0) set(data,i,roof-1,SHROOM);
    }

    private void cavern(int[] data,int i,int p,int x,int z,int y,int roof,int roll) {
        var h=plan.hall(p);
        int dx=x-h.x(),dz=z-h.z(),gap=roof-y;
        if(y<TRACK-1) {
            if(y<6) {
                set(data,i,y,roll%17==0?SEA_LIGHT:DEEP);
                for(int k=y+1;k<=6;k++) set(data,i,k,4);
            }
            if(Math.abs(Math.abs(dx)-11)<=2) {
                set(data,i,y,BRICK);
                if(dz%6==0 && Math.abs(dx)==13) set(data,i,y+1,LAMP);
            }
        } else if(roll%7==0) set(data,i,y,GRAVEL);
        if(plan.open && !h.great() && (Math.abs(dx)>16 || Math.abs(dz)>16)) {
            int zone=hash(map.seed,h.x(),h.z())%3;
            double patch=map.noise(x,z,9,638)+.3*map.noise(x,z,4,634);
            if(zone==0 && patch>.04) {
                set(data,i,y,MOSS);
                if(roll%13==0) set(data,i,y+1,SHROOM);
            } else if(zone==1 && patch>.42) {
                int size=Math.min(gap-4,1+(int)((patch-.42)*7));
                for(int k=0;k<size;k++) set(data,i,y+k,k==0?SPAR:CRYSTAL);
                if(roll%7==0) set(data,i,y+size-1,SEA_LIGHT);
            } else if(zone==2 && patch>.13) {
                set(data,i,y,patch>.6?COPPER:BASALT);
                if(roll%13==0) set(data,i,roof-1,GLOWSTONE);
            }
        }
        // Small pools of light keep the caverns legible without making the tunnels look outdoors.
        if(x%9==0 && z%9==0) set(data,i,y+3,GLOW);
        if(gap>17 && x%11==0 && z%11==0) set(data,i,roof-6,GLOW);
        if(h.great() && Math.abs(dx)>32 && Math.abs(dz)>10) {
            double pillar=Math.hypot((Math.abs(dx)-41)*.9,Math.abs(dz)-19)+map.noise(x,z,6,377)*2;
            if(pillar<10) {
                for(int k=y+1;k<roof;k++) {
                    double flare=Math.abs((k-y)*2.0/gap-1);
                    if(pillar<2.9+6*flare*flare+map.noise(x+k*.5,z,7,387)) set(data,i,k,rock(x,k,z,roll));
                }
                return;
            }
        }
        if(gap>10 && roll%123==0) set(data,i,roof-1,SHROOM);
        double formation=map.noise(x,z,5,341)+.28*map.noise(x,z,11,342);
        if(gap>11 && formation>.36) {
            int length=Math.min(gap/3,(int)((formation-.36)*gap*.46)+roll%3);
            for(int k=1;k<=length;k++) set(data,i,roof-k,k==length?TIP:k<=length/2?TUFF:DRIP);
        }
        if(y>=TRACK && Math.abs(dx)>12 && Math.abs(dz)>12 && formation>.54) {
            int spike=(int)Math.min(gap*.4,(formation-.53)*gap*.48);
            for(int k=1;k<=spike;k++) set(data,i,y+k,k==spike && roll%5==0?RED:k<=2?DEEP:DRIP);
        }
    }

    private void siding(int x,int z) {
        for(int a=-6;a<=5;a++) {
            put(x+a,TRACK,z,PLANK);
            put(x+a,TRACK+1,z,CROSS);
        }
        for(int a=-4;a<=-1;a++) {
            put(x+a,TRACK+1,z-2,CRATE);
            if(a!=-2) put(x+a,TRACK+2,z-2,a==-3?IRON:COAL);
        }
        put(x-2,TRACK+2,z-2,LAMP);
        put(x+1,TRACK+1,z,CART);
        put(x+5,TRACK+1,z,LOG);
        put(x-6,TRACK+1,z,LOG);
    }

    private void upperDrift(Hall hall) {
        int cx=hall.x()-19,level=TRACK+10;
        for(int k=19;k<=56;k++) for(int u=-2;u<=2;u++) {
            int x=cx+u,z=hall.z()-k;
            put(x,level,z,k<41?OAK_PLANK:ANDESITE);
            for(int y=1;y<=4;y++) put(x,level+y,z,0);
            if(u==0 && k>21 && k<52) put(x,level+1,z,RAIL);
            if(k>22 && Math.abs(u)==2) {
                if(k%6==0) {
                    post(x,z,Math.min(level,plan.floor[index(x,z)]),level+4,LOG);
                    put(x,level+5,z,OAK);
                } else put(x,level+1,z,FENCE_Z);
            }
            if(k>=24 && k%6==0) {
                put(x,level+5,z,BEAM_X);
                if(u==-1) put(x,level+4,z,HANG);
            }
        }
        put(cx+1,level+1,hall.z()-55,LAMP);
    }

    private void portal(int cx,int z) {
        for(int x=-3;x<=3;x++) {
            put(cx+x,TRACK+5,z,BEAM_X);
            if(Math.abs(x)==3) post(cx+x,z,TRACK+1,TRACK+5,OAK);
            if(Math.abs(x)==2) put(cx+x,TRACK+4,z,PLANK);
        }
        put(cx-2,TRACK+3,z,HANG);
        put(cx+2,TRACK+3,z,WEB);
        for(int side:new int[]{-1,1}) for(int k=1;k<=5;k++) {
            put(cx+side*3,TRACK+2,z+k,BEAM_Z);
            put(cx+side*3,TRACK+4,z+k,BEAM_Z);
        }
    }

    private void gallery(Hall h) {
        int cx=h.x(),cz=h.z()-20;
        // A walkable ore gallery over the main line. Stairs at both ends lead to the upper caches.
        for(int dx=-34;dx<=34;dx++) {
            int x=cx+dx,level=TRACK+Math.min(10,34-Math.abs(dx));
            for(int w=-2;w<=2;w++) {
                int z=cz+w;
                put(x,level,z,PLANK);
                for(int k=1;k<=3;k++) put(x,level+k,z,0);
                if(Math.abs(w)==2) {
                    put(x,level+1,z,FENCE_X);
                    if(dx%8==0) put(x,level+2,z,LAMP);
                    if(dx%8==0 && Math.abs(dx)>3) post(x,z,TRACK,level,LOG);
                }
                if(w==0 && Math.abs(dx)<23) put(x,level+1,z,CROSS);
                if(level>TRACK) put(x,level-1,z,BEAM_Z);
            }
        }
        if(h.pit() && plan.levels!=null) {
            for(int side:new int[]{-1,1}) {
                // The flared base of a natural pillar can cover the foot of a stair.
                for(int a=33;a<=36;a++) for(int b=0;b<=7;b++) {
                    int x=cx+side*a,z=cz+b;
                    if(b<=1 && a<=34) continue;
                    put(x,TRACK,z,ANDESITE);
                    for(int k=1;k<=4;k++) put(x,TRACK+k,z,0);
                }
            }
        }
        // Freight landing by the elevated branch.
        if(h.pit()) {
            put(cx-22,TRACK+11,cz+1,CRATE);
            put(cx-21,TRACK+11,cz+1,LAMP);
        }
    }

    private void headframe(int cx,int cz) {
        int base=TRACK;
        for(int u=-6;u<=6;u++) for(int v=-5;v<=5;v++) {
            int x=cx+u,z=cz+v,a=Math.abs(u),b=Math.abs(v);
            put(x,base,z,a==6 || b==5?BRICK:PLANK);
            for(int k=1;k<=27;k++) put(x,base+k,z,0);
            if(a<=4 && b<=4) {
                for(int k:new int[]{7,15,21}) {
                    if(a>=3 || b>=3) put(x,base+k,z,a==4?BEAM_Z:b==4?BEAM_X:PLANK);
                    if(a==4 || b==4) put(x,base+k+1,z,a==4?FENCE_Z:FENCE_X);
                }
                if(a==4 && b==4) {
                    post(x,z,base+1,base+24,OAK);
                    post(x,z,base+1,base+2,BRICK);
                    for(int k:new int[]{6,14,20,23}) put(x,base+k,z,RIM);
                }
                if(a==4 || b==4) {
                    int span=a==4?b:a;
                    for(int k:new int[]{7,15,21}) if(span>0) put(x,base+k-4+span,z,LOG);
                }
            }
            if(a<=5 && b<=5) {
                int top=base+27-a/2;
                put(x,top,z,RIM);
                if(a==5 || b==5) put(x,top-1,z,a==5?BEAM_Z:BEAM_X);
                if(a==4 && b==3) for(int k:new int[]{5,13,19,23}) put(x,base+k,z,HANG);
            }
            if(a<=1 && b<=1) {
                put(x,base+9,z,GRATE);
                put(x,base+13,z,GRATE);
                if(a==1 || b==1) post(x,z,base+10,base+12,BARS);
            }
        }
        post(cx,cz,base+14,base+26,CHAIN);
        put(cx,base+10,cz,WEB_LIGHT);
        for(int sign:new int[]{-1,1}) {
            for(int d=0;d<7;d++) {
                int x=cx+sign*(10-d);
                post(x,cz,base+2*d,base+2*d+2,LOG);
            }
            for(int y:new int[]{4,11,18,23}) put(cx+sign*3,base+y,cz+2,GLOW);
        }
        for(int k=1;k<=24;k++) put(cx+4,base+k,cz+5,LADDER);
        for(int side:new int[]{-1,1}) for(int y:new int[]{7,15,21}) {
            put(cx+3*side,base+y,cz+5,BEAM_Z);
            put(cx+3*side,base+y+1,cz+5,LAMP);
        }
        for(int a:new int[]{-3,3}) put(cx+a,base+1,cz+3,CRATE);
    }

    private void cascade(int cx,int cz) {
        for(int u=-4;u<=4;u++) for(int v=-3;v<=4;v++) {
            int x=cx+u,z=cz+v,p=index(x,z);
            int ceiling=plan.roof[p];
            if(ceiling==0 || plan.levels!=null && plan.levels.lower.get(p)) continue;
            if(Math.abs(u)<=1 && Math.abs(v)<=1) {
                for(int y=plan.floor[p]+1;y<ceiling;y++) put(x,y,z,WATER);
            } else if(Math.abs(u)+Math.abs(v)<6) {
                int top=plan.floor[p]+hash(map.seed,x,z)%4;
                post(x,z,plan.floor[p],top,BASALT);
                put(x,top+1,z,MOSS);
            }
        }
        for(int y=8;y<plan.roof[index(cx,cz)]-1;y+=8) put(cx, y,cz-2,GLOW);
    }

    private void station(Point pt) {
        int p=pt.pos(),x=x(p),z=z(p);
        int base=plan.walk(p);
        boolean stall=pt.kind()==Kind.TRADER || pt.kind()==Kind.STOREHOUSE;
        if(stall || pt.kind()==Kind.REST) {
            for(int a=-3;a<=3;a++) for(int b=-3;b<=3;b++) {
                put(x+a,base,z+b,PLANK);
                if(Math.abs(a)==3 && Math.abs(b)==3) post(x+a,z+b,base+1,base+4,LOG);
                if(stall) put(x+a,base+5,z+b,Math.abs(b)==3?BEAM_X:SLAB);
                if(Math.abs(a)==2 && Math.abs(b)==3) put(x+a,base+1,z+b,LAMP);
            }
            for(int a=-2;a<=2;a++) {
                put(x+a,base+1,z-2,CRATE);
                if(stall && a<1) put(x+a,base+2,z-2,CRATE);
            }
        }
        if(pt.kind()==Kind.TRAIL) return;
        if(plan.open && pt.kind()==Kind.CABIN) {
            // The ore formations may overlap a cache recessed into the wall.
            for(int dx=-3;dx<=3;dx++) for(int dz=-3;dz<=3;dz++)
                for(int k=1;k<=3;k++) put(x+dx,base+k,z+dz,0);
        }
        if(pt.kind()==Kind.CAMP || pt.hasLoot()) {
            put(x,base+1,z,CHEST);
            put(x,base+2,z,0);
            put(x-1,base+1,z,LAMP);
            put(x+1,base+1,z,CRATE);
        } else if(pt.kind()==Kind.REST) put(x,base+1,z,FIRE);
        else if(pt.kind()==Kind.SPRING) {
            for(int u=-2;u<=2;u++) for(int v=-2;v<=2;v++)
                put(x+u,base,z+v,u*u+v*v<=4?4:MOSS);
            put(x,base+1,z,SEA_LIGHT);
        }
    }
}
