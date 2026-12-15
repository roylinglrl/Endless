package dev.endless.world;

import java.util.*;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestLibrary.*;
import static dev.endless.world.ForestBlocks.hash;

/** A placement is shared across all tiles it intersects. Only the requested 16x16 volume is materialized. */
final class ForestLayout {
    private static final int SIDE=SIZE/16,AREA=SIZE*SIZE;
    private final ForestMap map;
    private final SnowMirror winter;
    private final BitSet reserved=new BitSet(AREA);
    private final List<List<Placement>> tiles=new ArrayList<>(SIDE*SIDE);
    private final int[] boxes;
    final int height;
    final List<Integer> secrets;

    record Placement(Piece piece,int center,int base,int transform,boolean site) {
        int xAt(Column c) {
            int x=transform<4?c.x():-c.x();
            return x(center)+switch(transform&3) { case 0->x; case 1->-c.z(); case 2->-x; default->c.z(); };
        }
        int zAt(Column c) {
            int x=transform<4?c.x():-c.x();
            return z(center)+switch(transform&3) { case 0->c.z(); case 1->x; case 2->-c.z(); default->-x; };
        }
    }
    ForestLayout(ForestMap m) {
        map=m;
        winter=m.snowMirror?new SnowMirror(m):null;
        for(int i=0;i<SIDE*SIDE;i++) tiles.add(new ArrayList<>());
        var blocked=new BitSet(AREA);
        var loot=new ArrayList<Integer>();
        int top=SEA+2;
        for(Point pt:m.interests) {
            top=Math.max(top,m.height(pt.pos())+18);
            int r=pt.kind()==Kind.CAMP && pt.feature()==Feature.BASIC?3:8;
            protect(pt.pos(),r);
            blocked.set(pt.pos());
            for(int p:pt.lootColumns()) loot.add(p+AREA*(m.height(p)+pt.feature().lootHeight()));
        }
        for(Camp camp:m.camps) {
            for(Guard g:camp.guards()) protect(g.pos(),2);
            for(int p:camp.chests()) {
                protect(p,2);
                loot.add(p+AREA*(m.height(p)+1));
            }
        }
        int entry=index(m.entrance().x(),m.entrance().z());
        protect(entry,m.cursed?21:winter==null?3:26);
        if(winter!=null) {
            var academy=m.library.pools.get("academy").pick(hash(m.seed,x(entry),z(entry)));
            top=Math.max(top,add(new Placement(academy,entry,m.height(entry),0,true),blocked));
        }
        protect(index(m.boss().x(),m.boss().z()),m.cursed?16:8);
        if(m.cursed) for(var piece:CursedForest.cemeteries(m,reserved))
            top=Math.max(top,add(piece,blocked));
        if(m.winter!=null) for(var arch:m.winter.arches(m,reserved))
            top=Math.max(top,add(arch,blocked));
        blocked.or(reserved);
        for(int p=0;p<AREA;p++) {
            top=Math.max(top,m.walkHeight(p)+2);
            if(m.tree(p)==0 || reserved.get(p)) continue;
            var pool=m.library.trees[m.treeHabitat(p).ordinal()];
            top=Math.max(top,scatter(m.treePiece(p),pool,p,blocked));
        }
        if(winter!=null) top=Math.max(top,winter.spires(reserved,blocked));
        var props=new BitSet(AREA);
        for(int p=0;p<AREA;p++) {
            if(m.water(p) || m.road(p)!=0 || reserved.get(p)) continue;
            if(m.clearing(p)>2 && !blocked.get(p)) {
                var pool=m.library.props[m.treeHabitat(p).ordinal()];
                int roll=hash(m.seed^0x47bcL,x(p),z(p));
                if(roll<pool.density()*2147483648.0 && spaced(props,p,pool.spacing())) {
                    props.set(p);
                    top=Math.max(top,scatter(pool.pick(hash(m.seed^0x3ab9L,x(p),z(p))),pool,p,blocked));
                }
            }
            // Conservative headroom for the secret route, without generating any ground plants yet.
            if(winter==null && coverRoll(p)%1000<325) blocked.set(p);
        }
        for(Point pt:m.interests) {
            var pool=m.library.pools.get(ForestLibrary.key(pt));
            if(pool==null) continue; // Basic camps and loose treasure have no building.
            int turn=switch(pt.forward()) { case SIZE->0; case -1->1; case -SIZE->2; case 1->3; default->throw new IllegalArgumentException(); };
            var piece=pool.pick(hash(m.seed, x(pt.pos()), z(pt.pos())));
            top=Math.max(top,add(new Placement(piece,pt.pos(),m.height(pt.pos()),turn,true),blocked));
        }
        secrets=ForestBlocks.hideChests(m,null,blocked);
        for(int p:secrets) loot.add(p+AREA*(m.height(p)+1));
        boxes=loot.stream().mapToInt(Integer::intValue).toArray();
        height=winter==null?top:top+1;
    }
    private void protect(int center,int r) {
        for(int dz=-r;dz<=r;dz++) reserved.set(center+dz*SIZE-r,center+dz*SIZE+r+1);
    }
    private int coverRoll(int p) { return hash(map.seed^0x8671L,x(p),z(p)); }
    private static boolean spaced(BitSet props,int p,int r) {
        if(x(p)<r || z(p)<r || x(p)>=SIZE-r || z(p)>=SIZE-r) return false;
        for(int dz=-r;dz<=0;dz++) {
            int q=props.nextSetBit(p+dz*SIZE-r);
            if(q>=0 && q<=p+dz*SIZE+r) return false;
        }
        return true;
    }
    private int scatter(Piece piece,Pool pool,int p,BitSet blocked) {
        int roll=hash(map.seed^0x71534L,x(p),z(p));
        int turn=(pool.rotate()?roll&3:0)|(pool.mirror()?roll&4:0);
        return add(new Placement(piece,p,map.height(p)+1,turn,false),blocked);
    }

    private int add(Placement place,BitSet blocked) {
        int left=SIZE,right=0,north=SIZE,south=0;
        for(var c:place.piece.columns()) {
            int x=place.xAt(c),z=place.zAt(c);
            if(x<0 || z<0 || x>=SIZE || z>=SIZE) continue;
            left=Math.min(left,x); right=Math.max(right,x);
            north=Math.min(north,z); south=Math.max(south,z);
            int p=index(x,z);
            if(place.base+c.bottom()<=map.walkHeight(p)+3) blocked.set(p);
        }
        for(int z=north/16;z<=south/16;z++) for(int x=left/16;x<=right/16;x++)
            tiles.get(z*SIDE+x).add(place);
        return place.base+place.piece.height();
    }

    // A cell packs a palette index and three orientation bits. Zero means air.
    void build(int tile,int[] data) {
        int left=tile%SIDE*16,north=tile/SIDE*16;
        Arrays.fill(data,0);
        for(int i=0;i<256;i++) ground(data,i,index(left+i%16,north+i/16));
        for(var place:tiles.get(tile)) for(var c:place.piece.columns()) {
            int x=place.xAt(c),z=place.zAt(c);
            if(x<left || x>=left+16 || z<north || z>=north+16) continue;
            int p=index(x,z),offset=(z-north)*16+x-left;
            if(!place.site && reserved.get(p)) continue;
            int floor=map.walkHeight(p),start=place.base+c.bottom();
            if(!place.site && c.bottom()==0 && map.road(p)==0 && !map.water(p) && map.clearing(p)>1) {
                for(int y=floor+1;y<start;y++) data[y*256+offset]=c.states()[0]*8+place.transform;
            }
            for(int i=0;i<c.states().length;i++) {
                int id=c.states()[i],y=start+i;
                if(id==0 || y<0) continue;
                int j=y*256+offset;
                if(!place.site) {
                    if(y<=floor || (map.road(p)!=0 && y<=floor+5)) continue;
                    if(y<=floor+3 && map.clearing(p)<=1) continue;
                    if(data[j]!=0 && p!=place.center && y!=floor+1) continue;
                }
                data[j]=id<0?0:id*8+place.transform;
            }
        }
        if(winter!=null) for(int i=0;i<256;i++) winter.snowCaps(data,i,index(left+i%16,north+i/16));
        for(int box:boxes) {
            int p=box%AREA,dx=x(p)-left,dz=z(p)-north;
            if(dx<0 || dx>15 || dz<0 || dz>15) continue;
            int i=box/AREA*256+dx+dz*16;
            data[i]=36*8;
            data[i+256]=0;
        }
    }

    private void ground(int[] data,int i,int p) {
        int y=map.height(p),h=hash(map.seed,x(p),z(p))%100;
        for(int j=0;j<y;j++) data[j*256+i]=(j<y-2?1:2)*8;
        if(winter!=null) {
            winter.terrain(data,i,p,h,reserved.get(p));
            return;
        }
        if(map.cursed) {
            CursedForest.ground(map,data,i,p,reserved.get(p),coverRoll(p));
            return;
        }
        int surface;
        if(map.water(p)) {
            surface=h<50?5:2;
            boolean post=map.bridge(p) && x(p)%4==0 && z(p)%4==0;
            for(int j=y+1;j<=SEA;j++) data[j*256+i]=(post?12:4)*8;
            if(map.bridge(p)) data[(SEA+1)*256+i]=7*8;
            else if(!reserved.get(p) && map.shore(p)>-6 && coverRoll(p)%100<(map.habitat(p)==Habitat.MARSH?15:3))
                data[(SEA+1)*256+i]=93*8;
        } else if(map.road(p)!=0) surface=h<(map.road(p)==2?58:20)?5:h<86?6:21;
        else {
            surface=ForestGroves.floor(map,p,h);
            int roll=coverRoll(p);
            if(!reserved.get(p) && roll%1000<325)
                data[(y+1)*256+i]=ForestGroves.groundcover(map,p,surface,roll/1000)*8;
        }
        data[y*256+i]=surface*8;
    }

    // The desktop exporter alone needs a complete voxel volume.
    ForestBlocks.Terrain export() {
        var data=new byte[AREA*height];
        var chunk=new int[256*height];
        for(int tile=0;tile<SIDE*SIDE;tile++) {
            build(tile,chunk);
            int first=index(tile%SIDE*16,tile/SIDE*16);
            for(int j=0;j<chunk.length;j++) {
                int p=first+j%16+(j/16%16)*SIZE+(j/256)*AREA;
                data[p]=(byte)(chunk[j]>>>3);
            }
        }
        return new ForestBlocks.Terrain(data,secrets);
    }
}
