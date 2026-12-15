package dev.endless.world;

import java.util.*;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestLibrary.*;
import static dev.endless.world.ForestBlocks.hash;

/** Small reusable, rotatable pieces. The stage saves this library alongside its seed. */
final class CursedForest {
    static final String GATE="cursed_gate",GRAVES="cursed_graves",ALTAR="cursed_altar",BRAZIER="cursed_brazier";
    private static final List<String> EXTRA=new ArrayList<>();
    private static int state(String block) {
        EXTRA.add("minecraft:"+block);
        return ForestBlocks.count()+EXTRA.size()-1;
    }
    private static final int ASH=state("pale_moss_block"),SOIL=state("soul_soil"),
            BRICK=state("deepslate_bricks"),CRACK=state("cracked_deepslate_bricks"),
            LINTEL=state("polished_deepslate"),CHISEL=state("chiseled_deepslate"),
            SLAB=state("deepslate_tile_slab"),WALL=state("deepslate_brick_wall"),
            BARS=state("iron_bars[east=true,west=true]"),SPIKE=state("iron_bars"),
            LIGHT=state("soul_lantern"),HANG=state("soul_lantern[hanging=true]"),
            CHAIN=state("iron_chain"),CANDLE=state("candle[candles=3,lit=true]"),
            SKULL=state("skeleton_skull[rotation=0]"),BLACK=state("blackstone"),
            BONE=state("bone_block"),RIB=state("bone_block[axis=x]"),WEB=state("cobweb"),
            STUMP=state("stripped_dark_oak_wood"),BARK=state("dark_oak_wood"),
            PALE=state("pale_oak_wood"),BLOOD=state("mangrove_roots"),
            LEAF=state("dark_oak_leaves[persistent=true,distance=1]"),
            GREY=state("pale_oak_leaves[persistent=true,distance=1]"),
            TENDRIL=state("pale_hanging_moss[tip=false]"),TIP=state("pale_hanging_moss[tip=true]"),
            LICHEN=state("sculk"),LILY=state("lily_pad"),ROSE=state("dead_bush"),
            SHADE=state("purple_stained_glass"),FLAME=state("soul_fire"),
            TILE=state("deepslate_tiles"),MOSS=83,TUFF=74,DIRT=6,WOOD=23,STONE=30,MOSSY=31;
    private static final class Library {
        static final ForestLibrary DATA=create();
    }
    static ForestLibrary library() { return Library.DATA; }

    private static final class Shape {
        private final Map<Integer,int[]> cells=new TreeMap<>();
        void block(int x,int y,int z,int id) {
            cells.computeIfAbsent((x+64)*128+z+64,k->new int[40])[y]=id;
        }
        void post(int x,int z,int from,int to,int id) {
            for(int y=from;y<=to;y++) block(x,y,z,id);
        }
        void line(int left,int right,int y,int z,int id) {
            for(int x=left;x<=right;x++) block(x,y,z,id);
        }
        Piece finish(int weight) {
            var columns=new ArrayList<Column>();
            int height=0;
            for(var e:cells.entrySet()) {
                int[] c=e.getValue();
                int a=0,b=c.length;
                while(a<b && c[a]==0) a++;
                while(b>a && c[b-1]==0) b--;
                if(a==b) continue;
                height=Math.max(height,b);
                columns.add(new Column(e.getKey()/128-64,e.getKey()%128-64,a,Arrays.copyOfRange(c,a,b)));
            }
            return new Piece(weight,height,List.copyOf(columns));
        }
    }
    private static Pool pool(Piece... pieces) { return new Pool(1,3,true,true,List.of(pieces)); }
    private static ForestLibrary create() {
        var pools=new LinkedHashMap<String,Pool>();
        Pool dead=new Pool(.78,5,true,true,List.of(tree(11,12,0),tree(15,17,0),tree(22,14,1),tree(21,11,0)));
        Pool thick=new Pool(.96,6,true,true,List.of(tree(37,19,2),tree(31,15,2),tree(36,22,2),tree(52,16,0)));
        Pool mist=new Pool(.87,5,true,true,List.of(tree(69,13,1),tree(63,17,1),tree(67,12,2),tree(86,14,0)));
        var bones=new Pool(.012,6,true,true,List.of(remains(0),remains(1),remains(2),remains(3)));
        for(Habitat h:Habitat.values()) {
            String key=h.name().toLowerCase(Locale.ROOT);
            pools.put("trees/"+key,switch(h) {
                case MARSH,BIRCH -> mist;
                case PINE,MUSHROOM -> thick;
                default -> dead;
            });
            pools.put("props/"+key,bones);
        }
        pools.put(GATE,pool(gate()));
        pools.put(GRAVES,pool(grave(0),grave(1),grave(2),grave(3),grave(4)));
        pools.put(ALTAR,pool(altar()));
        var brazier=new Shape();
        brazier.block(0,0,0,CHISEL);
        brazier.block(0,1,0,SOIL);
        brazier.block(0,2,0,FLAME);
        pools.put(BRAZIER,pool(brazier.finish(1)));
        pools.put("cabin",pool(chapel(false)));
        pools.put("storehouse",pool(crypt()));
        pools.put("ruin",pool(chapel(true)));
        pools.put("trader",pool(shelter(true)));
        pools.put("rest",pool(shelter(false)));
        pools.put("spring",pool(shrine(true)));
        pools.put("treasure",pool(shrine(false)));
        return new ForestLibrary(EXTRA,pools);
    }

    // Crooked boles, flared roots and staggered forks. Only baked once per variant.
    private static Piece tree(int seed,int height,int kind) {
        var s=new Shape();
        var r=new SplittableRandom(seed);
        int wood=kind==1?PALE:BARK,leaf=kind==1?GREY:LEAF;
        for(int[] d:new int[][]{{1,0},{0,-1},{-1,0},{0,1}}) {
            int reach=r.nextInt(2,5);
            for(int i=1;i<=reach;i++) s.post(d[0]*i,d[1]*i,0,i==1?r.nextInt(3,7):reach-i,i==reach?BLOOD:wood);
        }
        int x=0,z=0;
        for(int y=0;y<height;y++) {
            if(y>=4 && y%4==0) {
                s.block(x,y,z,wood);
                if(r.nextBoolean()) x+=r.nextBoolean()?1:-1; else z+=r.nextBoolean()?1:-1;
            }
            s.block(x,y,z,wood);
            if(y<height/2 && height>14) s.block(x+1,y,z,wood);
            if(y<5 || y%2==0) continue;
            double a=y*1.23+seed;
            int dx=(int)Math.round(Math.cos(a)*5),dz=(int)Math.round(Math.sin(a)*5);
            int px=x,pz=z,py=y,n=r.nextInt(3,7);
            for(int k=1;k<=n;k++) {
                int u=x+(int)Math.round(dx*k/5.),v=z+(int)Math.round(dz*k/5.);
                s.block(u,py,pz,wood);
                if(k>1 && r.nextBoolean()) py++;
                s.block(u,py,v,wood);
                s.block(u,py,pz,wood);
                if(k==n-1) s.post(px,pz,py,py+r.nextInt(2,5),wood);
                px=u;pz=v;
            }
            if(kind!=0 || y>height-3) {
                int radius=kind==2 || kind==1 && y>height/2?3:2;
                for(int u=-radius;u<=radius;u++) for(int v=-radius;v<=radius;v++) {
                    double d=Math.hypot(u,v)+r.nextDouble(-.65,.65);
                    if(d>radius) continue;
                    int top=py+(d<radius*.7?2:1);
                    s.post(px+u,pz+v,py+1,top,leaf);
                    if(d>1 && r.nextInt(7)==0) {
                        int low=Math.max(4,py-r.nextInt(1,5));
                        s.post(px+u,pz+v,low+1,py,TENDRIL);
                        s.block(px+u,low,pz+v,TIP);
                    }
                }
            } else if(y==5 && seed%3==0) {
                s.post(px,pz,py-2,py-1,CHAIN);
                s.block(px,py-3,pz,HANG);
            }
        }
        return s.finish(1);
    }

    private static void cross(Shape s,int x,int y,int z,int id) {
        s.post(x,z,y,y+3,id);
        s.line(x-1,x+1,y+2,z,id);
    }
    private static Piece grave(int style) {
        Shape s=new Shape();
        int face=style%2==0?MOSSY:BRICK;
        s.line(-1,1,0,0,SLAB);
        s.block(0,0,0,LINTEL);
        if(style==0 || style==3) cross(s,0,1,0,style==0?STONE:BLACK);
        else {
            s.post(0,0,1,style==4?1:2,face);
            if(style!=4) s.block(0,3,0,SLAB);
            if(style==1) s.block(0,2,0,CHISEL);
        }
        s.block(0,0,1,style==0?SKULL:style==3?LIGHT:style==2?CANDLE:SLAB);
        if(style==1 || style==4) s.block(0,0,2,SLAB);
        return s.finish(style==4?3:2);
    }
    private static Piece remains(int style) {
        Shape s=new Shape();
        if(style==0) {
            for(int a=-1;a<=1;a++) {
                s.line(-1,1,0,a*2,RIB);
                for(int d:new int[]{-1,1}) {
                    s.post(2*d,a*2,0,a==1?1:2,BONE);
                    if(a!=1) s.line(d<0?-2:1,d<0?-1:2,3,a*2,RIB);
                }
            }
            s.block(0,1,2,SKULL);
        } else if(style==1) {
            s.post(0,0,0,2,STUMP);
            s.block(0,3,0,WALL);
            s.block(0,4,0,SKULL);
            s.block(1,0,0,BLOOD);
        } else if(style==2) {
            s.block(0,0,0,SOIL);
            s.block(0,1,0,FLAME);
            s.block(-1,0,0,BLACK);
            s.block(1,0,0,LICHEN);
        } else {
            s.line(-1,1,0,0,TUFF);
            s.block(0,1,0,MOSS);
            s.block(1,1,0,ROSE);
        }
        return s.finish(style==0 || style==1?1:3);
    }
    private static Piece gate() {
        Shape s=new Shape();
        for(int d:new int[]{-1,1}) {
            for(int x=4;x<=12;x++) {
                s.block(d*x,0,0,x%3==0?CRACK:BRICK);
                if(x%4==0) {
                    int h=x==4?8:x==8?5:3;
                    s.post(d*x,0,1,h,BRICK);
                    s.block(d*x,h-1,0,CHISEL);
                    s.block(d*x,h+1,0,LINTEL);
                    s.block(d*x,h+2,0,x==4?SPIKE:LIGHT);
                    for(int z:new int[]{-1,1}) {
                        s.post(d*x,z,0,x==4?3:1,BLACK);
                        s.block(d*x,x==4?4:2,z,x==4?LIGHT:SKULL);
                    }
                } else s.post(d*x,0,1,2,BARS);
            }
            s.post(3*d,0,4,6,BRICK);
            s.block(2*d,6,0,LINTEL);
            s.post(2*d,0,4,5,CHAIN);
            s.block(2*d,3,0,HANG);
        }
        s.line(-4,4,7,0,LINTEL);
        s.line(-3,3,8,0,BRICK);
        s.line(-2,2,9,0,SLAB);
        s.block(0,7,1,CHISEL);
        for(int d:new int[]{-1,1}) {
            s.block(d*4,9,0,SOIL);
            s.block(d*4,10,0,FLAME);
            s.block(d,7,1,SLAB);
        }
        cross(s,0,9,0,BLACK);
        return s.finish(1);
    }
    private static Piece altar() {
        Shape s=new Shape();
        for(int x=-5;x<=5;x++) {
            int h=7-Math.abs(x);
            s.post(x,0,0,h,x%2==0?BRICK:CRACK);
            s.block(x,h+1,0,SLAB);
            if(Math.abs(x)<=1) s.post(x,0,1,4,LICHEN);
        }
        for(int d:new int[]{-1,1}) {
            s.post(d*4,1,0,6,LINTEL);
            s.block(d*4,7,1,SOIL);
            s.block(d*4,8,1,FLAME);
            s.post(d*2,1,0,1,CHISEL);
            s.block(d*2,2,1,SKULL);
        }
        cross(s,0,2,1,BONE);
        cross(s,0,8,0,BLACK);
        return s.finish(1);
    }
    private static Piece chapel(boolean ruin) {
        Shape s=new Shape();
        for(int z=-6;z<=5;z++) for(int x=-4;x<=4;x++) {
            int a=Math.abs(x),roll=hash(231,x,z);
            s.block(x,0,z,roll%4==0?MOSSY:BRICK);
            if(a==4 || z==-6 || z==5 && a>1) {
                int top=ruin?1+roll%5:5;
                s.post(x,z,1,top,roll%3==0?CRACK:BRICK);
                if((a==4 && z%3==0 || z==-6 && a<=1) && top>=4) s.post(x,z,2,4,SHADE);
                if(ruin && roll%4==0) s.block(x,top+1,z,CANDLE);
            }
            if(ruin && (z>-3 || x>0)) continue;
            if(z==-6 || z==5) s.post(x,z,5,9-a,LINTEL);
            s.block(x,10-a,z,TILE);
            if(a>0) s.block(x,11-a,z,SLAB);
        }
        for(int d:new int[]{-1,1}) {
            for(int z=-5;z<=4;z+=3) {
                s.post(5*d,z,1,ruin?2:4,MOSSY);
                s.block(5*d,ruin?3:5,z,SLAB);
            }
            s.post(2*d,6,1,3,LINTEL);
            s.block(2*d,4,6,LIGHT);
            s.post(d,-4,1,1,CHISEL);
            s.block(d,2,-4,CANDLE);
            for(int z=-2;z<=2;z+=2) s.line(d<0?-3:2,d<0?-2:3,1,z,WOOD);
        }
        if(!ruin) {
            cross(s,0,10,5,BLACK);
            s.post(0,5,6,8,SHADE);
            s.post(0,4,6,8,81);
            s.line(-2,2,5,6,TILE);
            s.line(-1,1,7,5,SHADE);
            for(int d:new int[]{-1,1}) {
                s.block(d,7,4,81);
                s.post(3*d,6,1,6,BRICK);
                s.block(3*d,7,6,SLAB);
                for(int z=-6;z<=5;z++) {
                    s.block(d*5,5,z,TILE);
                    s.block(d*5,6,z,SLAB);
                }
            }
            s.post(0,0,6,9,CHAIN);
            s.block(0,5,0,HANG);
        } else {
            cross(s,-3,1,-4,BLACK);
            s.block(-3,2,-5,WEB);
        }
        return s.finish(1);
    }
    private static Piece crypt() {
        Shape s=new Shape();
        for(int z=-4;z<=4;z++) for(int x=-4;x<=4;x++) {
            int edge=Math.max(Math.abs(x),Math.abs(z));
            s.block(x,0,z,BRICK);
            if(edge==4 && (z!=4 || Math.abs(x)>1)) s.post(x,z,1,4,hash(0,x,z)%3==0?MOSSY:BRICK);
            s.block(x,5,z,LINTEL);
            if(edge<4) s.block(x,6,z,BRICK);
            if(edge<3) s.block(x,7,z,SLAB);
        }
        for(int d:new int[]{-1,1}) {
            s.post(3*d,5,1,5,CHISEL);
            s.block(3*d,6,5,SOIL);
            s.block(3*d,7,5,FLAME);
            for(int z=-3;z<=2;z++) {
                s.block(d*3,1,z,STONE);
                s.block(d*3,2,z,z%2==0?SKULL:CANDLE);
            }
        }
        s.block(0,4,0,HANG);
        return s.finish(1);
    }
    private static Piece shelter(boolean trader) {
        Shape s=new Shape();
        for(int d:new int[]{-1,1}) {
            for(int z:new int[]{-3,3}) {
                s.post(d*4,z,1,4,BARK);
                s.block(d*4,5,z,LIGHT);
                if(!trader) s.block(d*4,4,z,CHISEL);
            }
            if(!trader) for(int z=-2;z<=2;z++) s.block(d*3,1,z,WOOD);
        }
        if(trader) {
            for(int z=-3;z<=3;z++) for(int x=-4;x<=4;x++)
                s.block(x,5-Math.abs(x)/3,z,x%2==0?53:51);
            s.line(-3,3,1,1,WOOD);
            s.block(-3,2,1,CANDLE);
            s.block(3,2,1,SKULL);
            s.line(-3,3,1,-3,28);
        } else s.block(0,1,0,33);
        return s.finish(1);
    }
    private static Piece shrine(boolean spring) {
        Shape s=new Shape();
        if(spring) s.block(0,1,0,32);
        for(int d:new int[]{-1,1}) {
            s.post(d*2,-1,1,3,MOSSY);
            s.block(d*2,4,-1,spring?LIGHT:SKULL);
        }
        s.line(-2,2,4,-2,BRICK);
        for(int d:new int[]{-1,1}) s.post(d*2,-2,1,3,BRICK);
        s.post(0,-2,1,3,spring?LICHEN:CHISEL);
        s.block(0,5,-2,CANDLE);
        return s.finish(1);
    }

    // Cluster headstones with a shared orientation and occasional gaps. Keep the
    // paths, guard spawn cells, and the edges of the water clear.
    static List<ForestLayout.Placement> cemeteries(ForestMap map,BitSet reserved) {
        var sites=new ArrayList<ForestLayout.Placement>();
        var graves=map.library.pools.get(GRAVES);
        var random=new SplittableRandom(map.seed^0x7a9b15L);
        int gate=index(map.entrance().x(),map.entrance().z()-7);
        sites.add(new ForestLayout.Placement(map.library.pools.get(GATE).pick(hash(map.seed,x(gate),z(gate))),gate,map.height(gate)+1,0,true));
        int altar=index(map.boss().x(),map.boss().z()-12);
        sites.add(new ForestLayout.Placement(map.library.pools.get(ALTAR).pick(hash(map.seed,x(altar),z(altar))),altar,map.height(altar)+1,0,true));
        for(int d:new int[]{-1,1}) {
            for(int x:new int[]{5,10}) for(int z:new int[]{-5,3,10}) {
                int p=gate+d*x+z*SIZE;
                sites.add(new ForestLayout.Placement(graves.pick(random.nextInt(Integer.MAX_VALUE)),p,map.height(p)+1,0,true));
            }
            for(int z:new int[]{-6,16}) {
                int p=gate+d*14+z*SIZE;
                sites.add(new ForestLayout.Placement(map.treePiece(p),p,map.height(p)+1,random.nextInt(4),true));
            }
        }
        var fire=map.library.pools.get(BRAZIER);
        for(var camp:map.camps) for(int sign:new int[]{-1,1}) {
            for(int a=0;a<16;a++) {
                int p=camp.center()+sign*(4+a%4)+SIZE*(a/4-2);
                if(reserved.get(p) || map.road(p)!=0 || map.water(p) || map.tree(p)!=0) continue;
                sites.add(new ForestLayout.Placement(fire.pick(hash(map.seed,x(p),z(p))),p,map.height(p)+1,0,true));
                reserved.set(p);
                break;
            }
        }
        for(int i=0;i<map.sites.size()+map.camps.size()+120;i++) {
            int center;
            if(i<map.sites.size()) {
                Site site=map.sites.get(i);
                center=index(site.x(),site.z());
            } else if(i<map.sites.size()+map.camps.size()) {
                center=map.camps.get(i-map.sites.size()).center();
            } else {
                int[] road=map.links.get(random.nextInt(map.links.size())).path();
                center=road[random.nextInt(road.length)]+random.nextInt(-15,16)+SIZE*random.nextInt(-15,16);
            }
            int turn=random.nextInt(4);
            for(int a=-2;a<=2;a++) for(int b=-2;b<=2;b++) {
                if(random.nextInt(4)==0) continue;
                int p=center+a*(turn%2==0?4:5)+SIZE*b*(turn%2==0?5:4);
                if(p<0 || p>=SIZE*SIZE || x(p)<5 || z(p)<5 || x(p)>=SIZE-5 || z(p)>=SIZE-5) continue;
                Piece piece=graves.pick(random.nextInt(Integer.MAX_VALUE));
                var place=new ForestLayout.Placement(piece,p,map.height(p)+1,turn,true);
                boolean clear=true;
                for(var c:piece.columns()) {
                    int q=index(place.xAt(c),place.zAt(c));
                    if(map.water(q) || map.road(q)!=0 || reserved.get(q) || map.tree(q)!=0 || map.height(q)!=map.height(p)) {
                        clear=false; break;
                    }
                }
                if(!clear) continue;
                sites.add(place);
                for(var c:piece.columns()) {
                    int q=index(place.xAt(c),place.zAt(c));
                    for(int dz=-1;dz<=1;dz++) reserved.set(q+dz*SIZE-1,q+dz*SIZE+2);
                }
            }
        }
        return sites;
    }

    static void ground(ForestMap map,int[] data,int i,int p,boolean reserved,int cover) {
        int y=map.height(p),x=x(p),z=z(p),h=hash(map.seed,x,z)%100;
        int floor;
        if(map.water(p)) {
            floor=h<40?SOIL:BLACK;
            for(int j=y+1;j<=SEA;j++) data[j*256+i]=(map.bridge(p) && x%4==0 && z%4==0?BARK:4)*8;
            if(map.bridge(p)) data[(SEA+1)*256+i]=WOOD*8;
            else if(!reserved && map.shore(p)>-4 && h<8) data[(SEA+1)*256+i]=LILY*8;
        } else if(map.road(p)!=0) {
            floor=h<28?TUFF:h<47?DIRT:h<57?MOSSY:h<67?5:map.road(p)==2?CRACK:17;
        } else {
            double patch=map.noise(x,z,8,429)+.36*map.noise(x,z,3,430);
            floor=switch(map.habitat(p)) {
                case MARSH -> patch>.42?LICHEN:patch<-.2?SOIL:72;
                case BIRCH -> patch<-.15?17:patch>.45?TUFF:ASH;
                case MUSHROOM -> patch>.38?LICHEN:patch<-.38?SOIL:17;
                case PINE -> patch>.4?MOSS:patch<-.15?17:DIRT;
                case RIDGE -> patch>.2?TUFF:patch<-.5?103:SOIL;
                default -> patch>.44?MOSS:patch<-.2?SOIL:DIRT;
            };
            if(!reserved && cover%1000<175) {
                int n=cover/1000%100;
                int id=n<2?LIGHT:n==2?SKULL:n<15?57:n<36?ROSE:89;
                if(id==89 && floor!=17 && floor!=DIRT && floor!=ASH) id=BLOOD;
                data[(y+1)*256+i]=id*8;
            }
        }
        data[y*256+i]=floor*8;
    }
}
