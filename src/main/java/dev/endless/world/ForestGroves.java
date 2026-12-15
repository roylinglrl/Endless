package dev.endless.world;

import java.util.SplittableRandom;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestBlocks.hash;

/** Forest vegetation in local voxel coordinates. Shared by the streamed lab and schematic export. */
final class ForestGroves {
    private static final int LAYER=SIZE*SIZE;
    private static final int TURF=3,COARSE=6,MOSS=16,PODZOL=17,RED_CAP=19,STEM=20,LOAM=21,
            LIGHT=48,BROWN_CAP=49,SPRUCE=13,RED_MUSHROOM=56,BROWN_MUSHROOM=57,
            CHERRY=59,PINK=60,BLOOM=61,LEAVES=62,PALE=63,BONE=64,TEAL=65,
            SILVER=66,BARK=67,DARK=68,ROOT=69,MANGROVE=70,WILLOW=71,MUD=72,
            MOSSY=73,TUFF=74,BASALT=75,AMETHYST=76,CALCITE=77,PURPLE=78,MAROON=79,
            EYE=80,MOON=81,GLOW=82,PALE_MOSS=83,CRYSTAL=84,PETALS=85,DAISY=86,
            PINK_TULIP=87,BUTTERCUP=88,FERN=89,GRASS=90,BLUE=91,FIREBUSH=92,LILY=93,
            HAIR=94,SPORES=95,AZALEA=96,WHITE=97,PINK_FLOWER=98,BUSH=99,BLUETS=100,
            BELL=101,CORN=102,DEEP=103,ASH=104;
    private static final int[] DIRS={1,SIZE,-1,-SIZE};
    private final ForestMap map;
    private final byte[] blocks;
    private final boolean[] reserved=new boolean[LAYER];
    private final SplittableRandom random;

    ForestGroves(ForestMap map,byte[] blocks) {
        this.map=map;
        this.blocks=blocks;
        random=new SplittableRandom(map.seed^0x6ab46219L);
        for(Point pt:map.interests) protect(pt.pos(),pt.kind()==Kind.CAMP && pt.feature()==Feature.BASIC?3:8);
        for(Camp c:map.camps) {
            for(Guard g:c.guards()) protect(g.pos(),2);
            for(int p:c.chests()) protect(p,2);
        }
        protect(index(map.entrance().x(),map.entrance().z()),3);
        protect(index(map.boss().x(),map.boss().z()),8);
    }
    private void protect(int p,int r) {
        for(int a=-r;a<=r;a++) for(int b=-r;b<=r;b++) reserved[p+a+b*SIZE]=true;
    }
    static int floor(ForestMap m,int p,int h) {
        double patch=m.patch(p)+(h-50)*.003;
        return floor(m.habitat(p),patch,m.shore(p)<2);
    }

    static int floor(Habitat habitat,double patch,boolean shore) {
        if(shore && habitat!=Habitat.RIDGE) return patch<-.15?LOAM:MOSS;
        return switch(habitat) {
            case MEADOW -> patch<-.32?MOSS:patch>.67?LOAM:TURF;
            case BIRCH -> patch<-.12?PALE_MOSS:patch>.48?MOSS:TURF;
            case PINE -> patch<-.22?MOSS:patch>.48?LOAM:patch>.31?COARSE:PODZOL;
            case MUSHROOM -> patch<-.39?LOAM:patch<.18?PODZOL:patch>.53?MOSS:TURF;
            case MARSH -> patch<-.24?MUD:patch>.49?LOAM:patch>.18?TURF:MOSS;
            case RIDGE -> patch<-.55?BASALT:patch<-.2?TUFF:patch<.08?MOSS:patch>.51?ASH:TURF;
        };
    }

    void grow() {
        for(int p=0;p<LAYER;p++) if(map.tree(p)>0 && !reserved[p]) {
            int h=map.tree(p),d=DIRS[random.nextInt(4)];
            switch(map.habitat(p)) {
                case MEADOW -> orchard(p,h,d);
                case BIRCH -> antlers(p,h,d);
                case PINE -> redwood(p,h,d);
                case MUSHROOM -> fungus(p,h,d);
                case MARSH -> banyan(p,h,d);
                case RIDGE -> windpine(p,h,d);
            }
        }
        for(int p=0;p<LAYER;p++) {
            if(reserved[p] || map.road(p)!=0 || map.tree(p)>0) continue;
            int h=hash(map.seed^0x8671L,x(p),z(p));
            if(map.water(p)) {
                if(map.shore(p)>-6 && h%100<(map.habitat(p)==Habitat.MARSH?15:3)) air(p,SEA+1,LILY);
                continue;
            }
            int y=map.height(p);
            if(blocks[p+(y+1)*LAYER]!=0) continue;
            if(map.clearing(p)>2 && h%100<3 && x(p)>5 && z(p)>5 && x(p)<SIZE-6 && z(p)<SIZE-6) {
                outcrop(p,y,h/100);
            } else if(h%1000<325) {
                air(p,y+1,groundcover(map,p,blocks[p+y*LAYER],h/1000));
            }
        }
    }

    static int groundcover(ForestMap map,int p,int floor,int seed) {
        return groundcover(map.habitat(p),map.patch(p),floor,seed);
    }

    static int groundcover(Habitat habitat,double patch,int floor,int seed) {
        if(floor!=TURF && floor!=PODZOL && floor!=MOSS && floor!=LOAM && floor!=PALE_MOSS) return 0;
        // Large patches have a common dominant plant, with occasional contrasting blooms.
        int r=seed%100;
        if(patch<-.38 && r>44) return 0;
        int plant=switch(habitat) {
            case MEADOW -> r<33?GRASS:r<45?DAISY:r<50?AZALEA:patch<0?PETALS:patch<.3?PINK_TULIP:BUTTERCUP;
            case BIRCH -> r<30?FERN:r<52?GRASS:patch<0?WHITE:patch<.28?BLUETS:CORN;
            case PINE -> r<52?FERN:r<70?BUSH:r<78?BROWN_MUSHROOM:r<80?RED_MUSHROOM:0;
            case MUSHROOM -> r<24?FERN:r<40?PINK_FLOWER:r<67?(patch<0?RED_MUSHROOM:BROWN_MUSHROOM):0;
            case MARSH -> r<35?FERN:r<49?FIREBUSH:r<69?BLUE:r<88?GRASS:0;
            case RIDGE -> r<30?FERN:r<43?PINK_FLOWER:r<57?CORN:0;
        };
        if((plant==RED_MUSHROOM || plant==BROWN_MUSHROOM) && floor!=PODZOL) return 0;
        return plant;
    }

    private void outcrop(int p,int y,int h) {
        switch(map.habitat(p)) {
            case RIDGE -> {
                if(h%5==0) {
                    // Uneven mineral clusters with a sideways spur on the tall central prism.
                    int d=DIRS[h%4],rise=3+h/7%4;
                    for(int a=-1;a<=1;a++) for(int b=-1;b<=1;b++) {
                        int q=p+a+b*SIZE;
                        if(!free(q)) continue;
                        int base=map.height(q),bits=hash(map.seed+703,x(q),z(q));
                        if(a*b!=0 && bits%3==0) continue;
                        int top=base+(q==p?rise:a*b==0?2+bits%2:1);
                        for(int j=base+1;j<=top;j++)
                            air(q,j,j==base+1?(bits%2==0?BASALT:DEEP):AMETHYST);
                        if(blocks[q+top*LAYER]==AMETHYST && q!=p+d)
                            air(q,top+1,bits%3==0?PURPLE:CRYSTAL);
                    }
                    if(free(p+d)) {
                        air(p+d,y+rise-1,AMETHYST);
                        air(p+d,y+rise,AMETHYST);
                        air(p+d,y+rise+1,PURPLE);
                    }
                } else {
                    air(p,y+1,h%3==0?CALCITE:TUFF);
                    if(h%4==0) air(p,y+2,BASALT);
                }
            }
            case MUSHROOM -> {
                if(h%3==0) {
                    air(p,y+1,STEM);
                    air(p,y+2,h%2==0?RED_CAP:LIGHT);
                }
            }
            case BIRCH -> air(p,y+1,h%3==0?CALCITE:PALE);
            case PINE,MARSH,MEADOW -> {
                int leaf=map.habitat(p)==Habitat.MEADOW?BLOOM:LEAVES;
                air(p,y+1,h%4==0?MOSSY:leaf);
                if(h%6==0) air(p,y+2,leaf);
                int q=p+DIRS[h%4];
                if(free(q)) air(q,map.height(q)+1,leaf);
            }
        }
    }

    private boolean free(int p) {
        return !reserved[p] && map.tree(p)==0 && map.road(p)==0 && !map.water(p) && map.clearing(p)>1;
    }
    private void air(int p,int y,int id) {
        int i=p+y*LAYER;
        if(blocks[i]==0 && !reserved[p] && (map.road(p)==0 || y>map.walkHeight(p)+5)) blocks[i]=(byte)id;
    }
    private void wood(int p,int y,int id) {
        if(reserved[p] || y<=map.walkHeight(p) || (map.road(p)!=0 && y<=map.walkHeight(p)+5)) return;
        if(map.tree(p)==0 && y<=map.height(p)+3 && !free(p)) return;
        blocks[p+y*LAYER]=(byte)id;
    }
    private void trunk(int p,int top,int id) {
        for(int j=map.height(p)+1;j<=top;j++) wood(p,j,id);
    }
    private static int turn(int d) { return Math.abs(d)==1?d*SIZE:-d/SIZE; }
    private void disk(int p,int y,int radius,int leaf,int fleck) {
        for(int a=-radius;a<=radius;a++) for(int b=-radius;b<=radius;b++) {
            int distance=a*a+b*b;
            if(distance>radius*radius+1 || (distance>radius*radius-1 && random.nextInt(5)==0)) continue;
            air(p+a+b*SIZE,y,random.nextInt(8)==0?fleck:leaf);
        }
    }
    private void tuft(int p,int y,int r,int leaf,int fleck) {
        disk(p,y,r,leaf,fleck);
        disk(p,y+1,r-1,leaf,fleck);
        disk(p,y-1,r-1,leaf,fleck);
    }
    private void hang(int p,int y,int id) {
        if(blocks[p+(y+1)*LAYER]!=0 && y>map.walkHeight(p)+3) air(p,y,id);
    }

    // Fork low and spread into an uneven, sweeping crown with bells under the tips.
    private void orchard(int p,int height,int d) {
        int y=map.height(p)+height;
        int leaf=random.nextInt(4)==0?BLOOM:PINK;
        trunk(p,y-2,CHERRY);
        for(int i=0;i<3;i++,d=turn(d)) {
            int length=random.nextInt(2,4);
            int base=Math.max(map.height(p)+4,y-3-random.nextInt(2));
            for(int j=1;j<=length;j++) {
                wood(p+j*d,base+j-1,CHERRY);
                wood(p+j*d,base+j,CHERRY);
            }
            int end=p+length*d, top=base+length+1;
            tuft(end,top,2,leaf,leaf);
            hang(end+d,top-2,random.nextInt(3)==0?BELL:HAIR);
        }
        tuft(p,y,2,leaf,leaf);
    }

    // Tall white forks with staggered blue-green buds at the ends.
    private void antlers(int p,int height,int d) {
        int y=map.height(p)+height, log=random.nextBoolean()?BONE:SILVER;
        trunk(p,y,log);
        int forks=height>13?3:2;
        for(int i=0;i<forks;i++,d=turn(d)) {
            int fork=y-4-i*2-random.nextInt(2),length=random.nextInt(2,4);
            for(int j=0;j<length;j++) {
                wood(p+d*(j+1),fork+j,log);
                wood(p+d*(j+1),fork+j+1,log);
            }
            int tip=p+length*d,level=fork+length+1;
            wood(tip,level,log);
            if(random.nextInt(3)!=0) {
                disk(tip,level+1,1,PALE,PALE);
                air(tip,level+2,random.nextInt(4)==0?MOON:TEAL);
                hang(tip+d,level,HAIR);
            } else {
                int t=tip+turn(d);
                wood(t,level,log);
                wood(t,level+1,log);
                air(t,level+2,MOON);
                disk(t,level+3,1,PALE,TEAL);
            }
        }
        tuft(p,y+1,2,PALE,PALE);
        air(p,y+3,TEAL);
    }

    // A heavy fluted base and irregular whorls. The largest trees carry luminous amber shelves.
    private void redwood(int p,int height,int d) {
        int y=map.height(p)+height;
        trunk(p,y,BARK);
        for(int side:DIRS) {
            int q=p+side;
            if(!free(q)) continue;
            int high=map.height(p)+random.nextInt(3,8);
            trunk(q,high,BARK);
            if(free(q+side)) trunk(q+side,high-3,BARK);
            if(height>19 && side==d) {
                wood(q,high-1,height>=23?EYE:LIGHT);
                air(q+side,high-2,BROWN_CAP);
            }
        }
        for(int j=height/2;j>0;j-=random.nextInt(2,4)) {
            int r=1+j/4;
            disk(p,y-j,r,SPRUCE,LEAVES);
            for(int k=0;k<2;k++,d=-d) {
                for(int n=1;n<=r;n++) wood(p+n*d,y-j,BARK);
                disk(p+r*d,y-j,1,SPRUCE,SPRUCE);
                hang(p+(r+1)*d,y-j-1,SPRUCE);
                int tip=p+r*d+turn(d),drop=random.nextInt(1,4);
                for(int depth=1;depth<=drop;depth++) hang(tip,y-j-depth,SPRUCE);
            }
            d=turn(d);
        }
        tuft(p,y,2,SPRUCE,SPRUCE);
        air(p,y+2,SPRUCE);
    }

    // A broad illuminated gill ring, speckled domes and smaller offset shelf fungi.
    private void fungus(int p,int height,int d) {
        int y=map.height(p)+height,r=height>=10?4:3;
        int cap=random.nextInt(4)==0?MAROON:RED_CAP;
        trunk(p,y-1,STEM);
        for(int a=-r;a<=r;a++) for(int b=-r;b<=r;b++) {
            int q=p+a+b*SIZE,dist=a*a+b*b;
            if(dist>r*r+1) continue;
            int top=y+(dist<=(r-2)*(r-2)?2:dist<=(r-1)*(r-1)?1:0);
            if(dist<(r-1)*(r-1)) air(q,y-1,(a==0 || b==0) && dist>0?LIGHT:STEM);
            for(int j=y;j<=top;j++) air(q,j,j==top && random.nextInt(12)==0?BROWN_CAP:cap);
            if(dist>=r*r-2 && random.nextInt(10)==0) hang(q,y-1,SPORES);
        }
        for(int i=0;i<(height>=10?2:1);i++,d=-d) {
            int level=y-3-i*3;
            wood(p+d,level,STEM);
            air(p+d*2,level,LIGHT);
            disk(p+d*2,level+1,1,BROWN_CAP,RED_CAP);
        }
    }

    // Tall arches lead into the ground. Leave gaps in the hanging green curtains.
    private void banyan(int p,int height,int d) {
        int y=map.height(p)+height;
        trunk(p,y,MANGROVE);
        for(int k=0;k<4;k++,d=turn(d)) {
            int q=p+3*d;
            if(k!=2 && free(q) && free(p+2*d) && free(p+d)) {
                trunk(q,y-5,ROOT);
                for(int j=1;j<=3;j++) {
                    wood(p+j*d,y-2-j,MANGROVE);
                    wood(p+j*d,y-1-j,MANGROVE);
                }
            }
            for(int j=1;j<=3;j++) wood(p+j*d,y-1,MANGROVE);
            tuft(q,y,2,WILLOW,LEAVES);
            for(int n=-2;n<=2;n++) {
                int edge=q+d+n*turn(d);
                int depth=random.nextInt(1,6);
                for(int j=1;j<=depth && y-j>map.walkHeight(edge)+3;j++) hang(edge,y-j,WILLOW);
                hang(edge,y-depth-1,random.nextInt(12)==0?GLOW:HAIR);
            }
        }
        tuft(p,y+1,3,WILLOW,LEAVES);
    }

    // All trees on one ridge lean with the prevailing wind, over exposed crystal seams.
    private void windpine(int p,int height,int d) {
        int y=map.height(p)+height;
        if(random.nextInt(5)!=0) d=DIRS[hash(map.seed,map.region(p),173)%4];
        int bend=Math.min(height-3,random.nextInt(2,5));
        trunk(p,y-bend,DARK);
        for(int j=1;j<=bend;j++) {
            wood(p+j*d,y-bend-1+j,DARK);
            wood(p+j*d,y-bend+j,DARK);
        }
        int side=random.nextBoolean()?turn(d):-turn(d);
        wood(p+d+side,y-bend+1,DARK);
        wood(p+d+2*side,y-bend+1,DARK);
        disk(p+2*d+2*side,y-bend+2,2,SPRUCE,PALE);
        disk(p+bend*d,y,3,SPRUCE,SPRUCE);
        disk(p+(bend+1)*d,y+1,2,SPRUCE,SPRUCE);
    }
}
