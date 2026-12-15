package dev.endless.world;

import java.util.Arrays;
import java.util.IdentityHashMap;
import static dev.endless.world.ForestBlocks.hash;
import static dev.endless.world.ForestMap.*;

/** Scenery outside the playable square. Coordinates are relative to its NW corner. */
final class ForestBoundary {
    static final int PAD=3, SIDE=SIZE/16+2*PAD, HEIGHT=96;
    static final int WALL=-1, WET_WALL=-2, SNOW=-3;
    private static final int STONE=1, WATER=4, GRAVEL=5, MOSS=16, MOSSY=73, TUFF=74, BASALT=75, DEEP=103;
    private final ForestMap map;
    private final IdentityHashMap<ForestLibrary.Piece,Integer> radii=new IdentityHashMap<>();
    private int reach;
    private final int[] heights=new int[18*18];
    final int[] blocks=new int[256*HEIGHT];

    ForestBoundary(ForestMap map) {
        this.map=map;
        if(map.library!=null) for(var pool:map.library.trees) for(var piece:pool.entries()) {
            int r=0;
            for(var c:piece.columns()) r=Math.max(r,Math.max(Math.abs(c.x()),Math.abs(c.z())));
            radii.put(piece,r);
            // Larger schematics cannot fit between the barrier and the far side of the ridge.
            if(r<PAD*8) reach=Math.max(reach,r);
        }
    }

    static int tile(int u,int v) { return (v+PAD)*SIDE+u+PAD; }
    private static int edge(int x,int z) {
        return index(Math.clamp(x,0,SIZE-1),Math.clamp(z,0,SIZE-1));
    }
    private static int outside(int x,int z) {
        return Math.max(Math.max(-x,x-SIZE+1),Math.max(-z,z-SIZE+1));
    }
    private static double smooth(double t) {
        t=Math.clamp(t,0,1);
        return t*t*(3-2*t);
    }

    private int surface(int x,int z) {
        int p=edge(x,z);
        double d=Math.hypot(x-x(p),z-z(p));
        if(d<=1) return map.height(p);
        // Continue the actual riverbed, not just sea level. Foothills take over gradually.
        double base=map.height(p);
        double warp=map.fbm(x,z,20,122);
        double range=map.fbm(x+warp*12,z-warp*10,51,126);
        double crest=1-Math.abs(map.noise(x,z,19,131));
        double rugged=map.fbm(x,z,9,134);
        double rise=d-1+Math.min(1,(d-1)/9)*(7*warp+3*rugged);
        double foothill=smooth(rise/21);
        double ridge=smooth((rise-10)/34);
        double summit=34+27*range+14*crest+9*rugged;
        double y=base+(13-base)*smooth(d/36)+foothill*(6+5*warp+3*rugged)+ridge*summit;
        return Math.clamp(Math.round(y),1,81);
    }

    private int rock(int x,int y,int z,int roll) {
        double band=map.noise(x+y*.8,z-y*1.8,12,140)+.24*map.noise(x,z,4,141);
        if(band<-.53) return DEEP;
        if(band<-.26) return BASALT;
        if(band>.3) return TUFF;
        return roll%13==0 && y<35?MOSSY:STONE;
    }

    // A one-column halo makes the rock shell continuous even when adjacent tiles load later.
    void build(int u,int v) {
        int left=u*16,north=v*16;
        Arrays.fill(blocks,0);
        for(int z=-1;z<=16;z++) for(int x=-1;x<=16;x++)
            heights[(z+1)*18+x+1]=surface(left+x,north+z);
        for(int i=0;i<256;i++) {
            int x=left+i%16,z=north+i/16,p=edge(x,z);
            int j=(i/16+1)*18+i%16+1,y=heights[j];
            int low=Math.min(Math.min(heights[j-1],heights[j+1]),Math.min(heights[j-18],heights[j+18]));
            boolean wall=outside(x,z)==1;
            int roll=hash(map.seed^0x2c983L,x,z);
            double patch=map.fbm(x,z,14,143);
            boolean cliff=y-low>=2 || y>32+patch*9 && y-low>=1;
            // The entire outside is inaccessible. Only the exposed strata need blocks.
            for(int h=wall?0:Math.max(0,Math.min(low,y)-3);h<y;h++)
                blocks[h*256+i]=8*(h>=y-2 && !cliff && y<34?2:rock(x,h,z,roll+h));
            int skin;
            if(y<=SEA) skin=GRAVEL*8;
            else if(map.snowMirror && y-low<2 || y>58+patch*9 && y-low<3) skin=SNOW;
            else if(map.snowMirror || cliff || y>38+patch*9) skin=rock(x,y,z,roll)*8;
            else {
                int soil=ForestGroves.floor(map.habitat(p),patch,y<=SEA+2);
                skin=8*(y-low==1 && roll%5==0?MOSS:soil);
                if(!wall && roll%3==0)
                    blocks[(y+1)*256+i]=ForestGroves.groundcover(map.habitat(p),patch,soil,roll/100)*8;
            }
            blocks[y*256+i]=skin;
            for(int h=y+1;h<=SEA;h++) blocks[h*256+i]=wall && !map.snowMirror?WET_WALL:WATER*8;
            if(wall) for(int h=Math.max(y,SEA)+1;h<HEIGHT;h++) blocks[h*256+i]=WALL;
        }
        if(map.library!=null) grove(left,north);
    }

    private void grove(int left,int north) {
        // Sample the same jittered grid from either side of a chunk seam, without loading its neighbour.
        final int step=5;
        for(int gz=Math.floorDiv(north-reach,step);gz<=Math.floorDiv(north+15+reach,step);gz++)
            for(int gx=Math.floorDiv(left-reach,step);gx<=Math.floorDiv(left+15+reach,step);gx++) {
                int roll=hash(map.seed^0x7a31L,gx,gz);
                int x=gx*step+roll%4,z=gz*step+(roll>>4)%4;
                int d=outside(x,z);
                if(d<2 || d>=PAD*16) continue;
                int y=surface(x,z);
                if(y<=SEA || y>37+map.noise(x,z,17,151)*8) continue;
                var habitat=d<15?map.treeHabitat(edge(x,z)):Habitat.PINE;
                var pool=map.library.trees[habitat.ordinal()];
                double density=pool.density()*Math.min(1,step*step*1.2/(pool.spacing()*pool.spacing()));
                if(hash(map.seed^0xfa3L,x,z)>=density*2147483648.0) continue;
                var piece=pool.pick(hash(map.seed^0xb42L,x,z));
                int radius=radii.get(piece);
                if(d<=radius+1 || d+radius>PAD*16 || y+piece.height()>=HEIGHT) continue;
                int turn=(pool.rotate()?(roll>>9)&3:0)|(pool.mirror()?(roll>>9)&4:0);
                var shape=new ForestLayout.Placement(piece,0,y+1,turn,false);
                for(var c:piece.columns()) {
                    int dx=x+shape.xAt(c)-left,dz=z+shape.zAt(c)-north;
                    if(dx<0 || dx>=16 || dz<0 || dz>=16) continue;
                    int offset=dz*16+dx,ground=heights[(dz+1)*18+dx+1];
                    int bottom=y+1+c.bottom();
                    if(c.bottom()==0 && c.states()[0]>0)
                        for(int h=ground+1;h<bottom;h++) blocks[h*256+offset]=c.states()[0]*8+turn;
                    for(int k=0;k<c.states().length;k++) {
                        int h=bottom+k,id=c.states()[k];
                        if(h<=ground || id<=0) continue;
                        int at=h*256+offset;
                        if(blocks[at]==0 || h==ground+1 || c.x()==0 && c.z()==0) blocks[at]=id*8+turn;
                    }
                }
            }
    }
}
