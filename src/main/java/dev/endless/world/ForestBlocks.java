package dev.endless.world;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import static dev.endless.world.ForestMap.*;

/** Identical block columns for the lab and portable terrain export. */
public final class ForestBlocks {
    private ForestBlocks() {}
    public static int hash(long seed,int x,int z) {
        int h=(int)(seed^(seed>>>32))+x*0x3df15179+z*0x6937e2db;
        h^=h>>>16; h*=0x45d9f3b; h^=h>>>16;
        return h & Integer.MAX_VALUE;
    }
    public static String name(int id) { return BLOCKS[id]; }
    public static int count() { return BLOCKS.length; }
    private static final String[] BLOCKS={
        "air","stone","dirt","grass_block","water","gravel","coarse_dirt","spruce_planks",
        "oak_log","oak_leaves[persistent=true]","birch_log","birch_leaves[persistent=true]",
        "spruce_log","spruce_leaves[persistent=true]","dark_oak_log","dark_oak_leaves[persistent=true]",
        "moss_block","podzol","cobblestone","red_mushroom_block","mushroom_stem","rooted_dirt",
        "oak_planks","dark_oak_planks","bricks","glass","lantern","hay_block","bookshelf",
        "crafting_table","stone_bricks","mossy_stone_bricks","sea_lantern","campfire",
        "blue_wool","white_wool","chest","red_wool","yellow_wool","honey_block","beehive",
        "slime_block","coal_block","iron_block","magma_block","pumpkin","bell","anvil",
        "shroomlight","brown_mushroom_block","lime_wool","black_wool","orange_wool","purple_wool",
        "waxed_copper_block","packed_mud","red_mushroom","brown_mushroom","gold_block",
        "cherry_wood","cherry_leaves[persistent=true]","flowering_azalea_leaves[persistent=true]","azalea_leaves[persistent=true]","pale_oak_leaves[persistent=true]",
        "birch_wood","warped_wart_block","stripped_pale_oak_wood","spruce_wood","dark_oak_wood",
        "mangrove_roots","mangrove_wood","mangrove_leaves[persistent=true]","mud","mossy_cobblestone",
        "tuff","smooth_basalt","amethyst_block","calcite","purple_stained_glass",
        "nether_wart_block","ochre_froglight","pearlescent_froglight","verdant_froglight","pale_moss_block",
        "amethyst_cluster","pink_petals","oxeye_daisy","pink_tulip","dandelion",
        "fern","short_grass","blue_orchid","firefly_bush","lily_pad",
        "hanging_roots","spore_blossom","flowering_azalea","lily_of_the_valley","allium",
        "bush","azure_bluet","lantern[hanging=true]","cornflower","deepslate",
        "gray_terracotta"
    };
    private static final int OAK=22,DARK=23,BRICK=24,GLASS=25,LANTERN=26,HAY=27,BOOKS=28,
            WORKBENCH=29,STONE_BRICK=30,MOSSY=31,LIGHT=32,FIRE=33,BLUE=34,WHITE=35,CHEST=36;
    private static final int LAYER=SIZE*SIZE;
    public record Terrain(byte[] blocks,List<Integer> secrets) {}
    public static byte[] blocks(ForestMap m) { return generate(m).blocks(); }
    public static Terrain generate(ForestMap m) {
        if(m.library!=null) return new ForestLayout(m).export();
        int top=0;
        for(int i=0;i<LAYER;i++) top=Math.max(top,m.walkHeight(i)+m.tree(i)+(m.lush?5:2));
        for(Point point:m.interests) top=Math.max(top,m.height(point.pos())+17);
        byte[] data=new byte[(top+1)*LAYER];
        for(int i=0;i<LAYER;i++) {
            int y=m.height(i), h=hash(m.seed,x(i),z(i))%100;
            for(int j=0;j<y;j++) data[j*LAYER+i]=(byte)(j<y-2?1:2);
            int surface;
            if(m.water(i)) {
                surface=h<50?5:2;
                for(int j=y+1;j<=SEA;j++) data[j*LAYER+i]=4;
                if(m.bridge(i)) {
                    data[(SEA+1)*LAYER+i]=7;
                    if(x(i)%4==0 && z(i)%4==0)
                        for(int j=y+1;j<=SEA;j++) data[j*LAYER+i]=12;
                }
            } else if(m.road(i)!=0) {
                surface=h<(m.road(i)==2?58:20)?5:h<86?6:21;
            } else if(m.lush) {
                surface=ForestGroves.floor(m,i,h);
            } else {
                surface=switch(m.habitat(i)) {
                    case MARSH -> h<57?16:3;
                    case RIDGE -> h<25?1:h<34?18:3;
                    case MUSHROOM,PINE -> m.clearing(i)>0 && h<68?17:3;
                    default -> h<8?16:3;
                };
            }
            data[y*LAYER+i]=(byte)surface;
        }
        if(m.lush) new ForestGroves(m,data).grow();
        else legacyTrees(m,data);
        for(Point point:m.interests) {
            if(point.feature()==Feature.BASIC) new Plot(point,m.height(point.pos()),data).build();
            else {
                if(point.feature()==Feature.SMITH) new Plot(point,m.height(point.pos()),data).hearth();
                ForestDetails.build(point,m.height(point.pos()),data);
            }
        }
        for(Camp camp:m.camps) for(int p:camp.chests()) data[(m.height(p)+1)*LAYER+p]=CHEST;
        var secrets=hideChests(m,data,null);
        for(int p:secrets) data[(m.height(p)+1)*LAYER+p]=CHEST;
        return new Terrain(data,secrets);
    }

    private static void legacyTrees(ForestMap m,byte[] data) {
        for(int i=0;i<LAYER;i++) if(m.tree(i)>0) {
            int trunk=switch(m.habitat(i)) {
                case BIRCH -> 10;
                case PINE,RIDGE -> 12;
                case MUSHROOM -> hash(m.seed,x(i),z(i))%4==0?20:14;
                default -> 8;
            };
            int crown=m.height(i)+m.tree(i);
            for(int j=m.height(i)+1;j<=crown;j++) data[j*LAYER+i]=(byte)trunk;
            for(int dy=trunk==12?-4:-1;dy<=2;dy++) {
                int r=trunk==12?(dy>=1?1:dy%2==0?2:1):dy>=1?1:2;
                for(int z=-r;z<=r;z++) for(int x=-r;x<=r;x++) {
                    if(Math.abs(x)+Math.abs(z)>r+1 || (dy==2 && (x!=0||z!=0))) continue;
                    int p=(crown+dy)*LAYER+i+x+z*SIZE;
                    if(data[p]==0) data[p]=(byte)(trunk==20?19:trunk+1);
                }
            }
        }
    }

    // Search the finished blocks, so a low canopy or a building cannot seal off a cache.
    // This pass never edits the public map or advances its generator.
    static List<Integer> hideChests(ForestMap m,byte[] data,java.util.BitSet blocked) {
        var random=new SplittableRandom(m.seed^0xb967c84ad1L);
        int wanted=1+random.nextInt(2);
        var result=new ArrayList<Integer>(wanted);
        int[] queue=new int[LAYER], dirs={1,-1,SIZE,-SIZE};
        byte[] steps=new byte[LAYER];
        int n=0;
        for(int i=0;i<LAYER;i++) if(m.road(i)!=0) {
            queue[n++]=i;
            steps[i]=1;
        }
        for(int k=0;k<n;k++) {
            int p=queue[k];
            if(steps[p]>=65 || x(p)==0 || x(p)==SIZE-1 || z(p)==0 || z(p)==SIZE-1) continue;
            for(int d:dirs) {
                int q=p+d;
                if(steps[q]!=0 || m.water(q) || Math.abs(m.height(q)-m.walkHeight(p))>1) continue;
                if(blocked!=null) {
                    if(blocked.get(q)) continue;
                    queue[n++]=q;
                    steps[q]=(byte)(steps[p]+1);
                    continue;
                }
                int floor=m.height(q)*LAYER+q;
                if(data[floor]==0 || data[floor+LAYER]!=0 || data[floor+2*LAYER]!=0) continue;
                if(m.height(q)>m.walkHeight(p) && data[floor+2*LAYER-d]!=0) continue;
                if(m.height(q)<m.walkHeight(p) && data[floor+3*LAYER]!=0) continue;
                queue[n++]=q;
                steps[q]=(byte)(steps[p]+1);
            }
        }
        // Prefer a trunk immediately beside the chest. Fall back to more open woods on sparse maps.
        for(int pass=0;pass<2 && result.size()<wanted;pass++) {
            for(int i=n;i>0 && result.size()<wanted;) {
                int j=random.nextInt(i), p=queue[j];
                queue[j]=queue[--i];
                queue[i]=p;
                if(steps[p]<19 || x(p)<16 || x(p)>=SIZE-16 || z(p)<16 || z(p)>=SIZE-16
                        || m.clearing(p)<3) continue;
                boolean cover=false;
                for(int d:dirs) if(m.tree(p+d)>0) cover=true;
                if(pass==0 && !cover) continue;
                if(distance(p,m.entrance())<40 || distance(p,m.boss())<40) continue;
                boolean far=true;
                for(Point pt:m.interests) if(Math.hypot(x(pt.pos())-x(p),z(pt.pos())-z(p))
                        <(pt.kind()==Kind.CAMP?48:28)) { far=false; break; }
                for(int q:result) if(Math.hypot(x(q)-x(p),z(q)-z(p))<140) far=false;
                if(far) result.add(p);
            }
        }
        return List.copyOf(result);
    }
    private static double distance(int p,Site site) {
        return Math.hypot(x(p)-site.x(),z(p)-site.z());
    }
    // Coordinates are relative to the entrance, with +front pointing towards the connecting trail.
    private record Plot(Point point,int floor,byte[] blocks) {
        void put(int x,int y,int z,int block) {
            blocks[(floor+y)*LAYER+point.at(x,z)]=(byte)block;
        }
        private void post(int x,int z,int height) {
            for(int y=1;y<=height;y++) put(x,y,z,12);
        }
        void build() {
            switch(point.kind()) {
                case CABIN,STOREHOUSE -> house(point.kind()==Kind.STOREHOUSE);
                case RUIN -> ruin();
                case REST -> hearth();
                case TRADER -> market();
                case SPRING -> pool();
                default -> {}
            }
            if(point.hasLoot()) put(0,1,0,CHEST);
        }
        private void house(boolean barn) {
            int w=barn?5:4, d=barn?3:4;
            int wall=barn?7:OAK, roof=barn?BRICK:DARK;
            for(int x=-w;x<=w;x++) for(int z=-d;z<=d;z++) {
                put(x,0,z,wall);
                boolean side=Math.abs(x)==w,end=Math.abs(z)==d;
                if(!side && !end) continue;
                if(side && end) { post(x,z,4); continue; }
                int height=end?4+(w-Math.abs(x)):4;
                for(int y=1;y<=height;y++) {
                    if(z==d && Math.abs(x)<=(barn?2:1) && y<=3) continue;
                    boolean glass=y==2 && (side?Math.abs(z)<=1:Math.abs(x)==w-2);
                    put(x,y,z,glass?GLASS:y==1?18:wall);
                }
            }
            for(int x=-w-1;x<=w+1;x++) for(int z=-d-1;z<=d+1;z++) {
                int y=5+w-Math.abs(x);
                put(x,y,z,x==0?12:roof);
            }
            for(int x:new int[]{-w+1,w-1}) {
                put(x,1,d+1,18);
                put(x,2,d+1,LANTERN);
                for(int z=-d+1;z<=-d+2;z++) put(x,1,z,barn?HAY:BOOKS);
            }
            if(!barn) {
                put(-w+1,1,1,WORKBENCH);
                for(int y=1;y<=8;y++) put(w-1,y,-d+1,18);
            } else {
                put(-w+1,2,-d+1,HAY);
                put(w-1,1,1,8);
            }
        }
        private void ruin() {
            for(int x=-4;x<=4;x++) for(int z=-4;z<=4;z++) {
                int h=hash(point.pos(),x,z);
                put(x,0,z,h%3==0?16:STONE_BRICK);
                if((Math.abs(x)==4 || z==-4) && h%7!=0) {
                    for(int y=1;y<=1+h%4;y++) put(x,y,z,(h+y)%2==0?MOSSY:STONE_BRICK);
                }
            }
            for(int x:new int[]{-2,2}) {
                for(int y=1;y<=4;y++) put(x,y,4,STONE_BRICK);
                put(x,5,4,MOSSY);
            }
            for(int x=-1;x<=1;x++) put(x,4,4,MOSSY);
            put(0,0,2,LIGHT);
        }
        private void hearth() {
            for(int x=-4;x<=4;x++) for(int z=-4;z<=4;z++) {
                if(x*x+z*z<=16) put(x,0,z,x*x+z*z<=4?18:6);
            }
            put(0,1,0,FIRE);
            for(int side:new int[]{-3,3}) for(int z=-1;z<=1;z++) put(side,1,z,8);
            for(int x:new int[]{-3,3}) { post(x,-4,3); put(x,4,-4,LANTERN); }
            for(int x=-3;x<=3;x++) for(int z=-6;z<=-4;z++) put(x,3,z,7);
            for(int x=-2;x<=2;x++) put(x,1,-6,12);
        }
        private void market() {
            for(int x=-4;x<=4;x++) for(int z=-3;z<=3;z++) {
                put(x,0,z,7);
                put(x,Math.abs(z)==3?4:5,z,(x&1)==0?BLUE:WHITE);
            }
            for(int x:new int[]{-3,3}) {
                post(x,-2,4);
                post(x,2,4);
                put(x,1,3,18);
                put(x,2,3,LANTERN);
            }
            for(int x=-2;x<=2;x++) {
                put(x,1,-2,BOOKS);
                if(x!=-2) put(x,1,1,OAK);
            }
        }
        private void pool() {
            for(int x=-3;x<=3;x++) for(int z=-3;z<=3;z++) {
                int r=x*x+z*z;
                if(r<=10) put(x,0,z,r<7?4:MOSSY);
            }
            put(0,0,0,STONE_BRICK);
            put(0,1,0,LIGHT);
            for(int x:new int[]{-2,2}) for(int y=1;y<=3;y++) put(x,y,-2,MOSSY);
        }
    }
}
