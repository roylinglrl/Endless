package dev.endless.world;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.SplittableRandom;

/** Complete stage plan in block coordinates. No chunk loading, registries or world mutations. */
public final class ForestMap {
    public static final int SIZE = 640, SEA = 5;
    private static final int GRID = 4, N = SIZE / GRID;
    private static final int[] DX = {-1,0,1,-1,1,-1,0,1}, DZ = {-1,-1,-1,0,0,1,1,1};
    public enum Habitat { MEADOW, BIRCH, PINE, MUSHROOM, MARSH, RIDGE }
    public record Site(int x, int z, int radius, Habitat habitat) {
        double distance(Site b) { return Math.hypot(x - b.x, z - b.z); }
    }
    public record Link(int from, int to, boolean main, int[] path) {}
    public final long seed;
    static final int PLAN=6;
    final ForestLibrary library;
    final boolean lush, snowMirror, cursed;
    final WinterBiomes winter;
    final MinePlan mine;
    public final List<Site> sites;
    public final List<Link> links;
    public final List<Camp> camps;
    public final List<Point> interests;
    public enum Kind { CAMP, TREASURE, TRADER, REST, CABIN, STOREHOUSE, RUIN, SPRING, TRAIL, EVENT }
    public enum Feature {
        BASIC(0,""),
        FRUIT(1,"烂果沟"), BEACH(2,"船狗搁浅滩"), HOLLOW(3,"会响的空树"), CAPS(7,"菌伞高台"), BANYAN(8,"吞船老榕"),
        WALK(12,"树冠栈道"), BOUNCE(13,"弹菇斜坡"), FALLS(14,"双层瀑布"), WIND(15,"风倒林带"), TUNNEL(16,"獾洞坡"),
        NEST(17,"喜鹊的亮巢"), WELL(19,"干井侧室"), SPLIT(21,"雷劈树心"), CELLAR(22,"鼹鼠储粮室"), WRECK(24,"旱季沉船"),
        POST(25,"吊在树上的邮局"), MILL(26,"苔封水磨坊"), APIARY(27,"废弃蜂房"), RESIN(28,"树脂工棚"),
        KILNS(29,"烧炭窑群"), FISH(30,"高脚晾鱼屋"), LOOKOUT(31,"林务瞭望塔"), GLASSHOUSE(32,"坍塌的苗木温室"),
        RAIN(35,"蘑菇雨"), SMITH(40,"借宿的铁匠"), TREEHOUSE(45,"长在树上的屋子"), FLOWER(47,"贪嘴的腐花"), BELL(48,"被森林吞掉的钟楼");
        public final int id;
        public final String title;
        Feature(int id,String title) { this.id=id; this.title=title; }
        public boolean waterside() {
            return this==BEACH || this==BANYAN || this==FALLS || this==WRECK || this==MILL || this==FISH;
        }
        public int lootHeight() {
            return switch(this) {
                case NEST,POST -> 6;
                case LOOKOUT -> 10;
                case TREEHOUSE -> 8;
                case FISH -> 4;
                case CELLAR -> -1;
                case WELL -> -2;
                default -> 1;
            };
        }
    }
    public record Point(Kind kind,int pos,int forward,Feature feature) {
        public Point(Kind kind,int pos,int forward) { this(kind,pos,forward,Feature.BASIC); }
        public boolean lootAt(int p) { return hasLoot() && (p==pos || feature==Feature.WRECK && p==at(0,-3)); }
        public List<Integer> lootColumns() {
            if(!hasLoot()) return List.of();
            return feature==Feature.WRECK?List.of(pos,at(0,-3)):List.of(pos);
        }
        public boolean building() { return kind==Kind.CABIN || kind==Kind.STOREHOUSE || kind==Kind.RUIN; }
        public boolean hasLoot() { return building() || kind==Kind.TREASURE; }
        public int at(int right,int front) {
            int across=Math.abs(forward)==SIZE?forward/SIZE:-forward*SIZE;
            return pos+right*across+front*forward;
        }
    }
    private final byte[] region = new byte[SIZE*SIZE], elevation = new byte[SIZE*SIZE];
    private final byte[] road = new byte[SIZE*SIZE], trees = new byte[SIZE*SIZE];
    private final float[] wet = new float[SIZE*SIZE], wild = new float[SIZE*SIZE], relief = new float[SIZE*SIZE];
    private final SplittableRandom random;

    public static int index(int x, int z) { return z * SIZE + x; }
    public static int x(int index) { return index % SIZE; }
    public static int z(int index) { return index / SIZE; }
    public int region(int i) { return region[i]; }
    public Habitat habitat(int i) { return sites.get(region[i]).habitat; }
    public int height(int i) { return elevation[i]; }
    public boolean water(int i) { return wet[i] <= 0; }
    public boolean bridge(int i) { return road[i] != 0 && water(i); }
    public int walkHeight(int i) { return bridge(i) ? SEA + 1 : snowMirror && water(i) ? SEA : height(i); }
    public int road(int i) { return road[i]; } // 2 main road, 1 side trail
    public int tree(int i) { return trees[i]; } // trunk height, zero for an empty column
    public double clearing(int i) { return wild[i]; } // negative inside a clearing
    public Site entrance() { return sites.getFirst(); }
    public Site boss() { return sites.getLast(); }

    static ForestMap mine(long seed) { return mine(seed,MinePlan.VERSION); }
    static ForestMap mine(long seed,int version) {
        return mine(seed,version,null);
    }
    static ForestMap mine(long seed,int version,ForestLibrary templates) {
        return new ForestMap(seed,PLAN,templates,false,version);
    }

    private ForestMap(long seed,int plan,ForestLibrary library,boolean snowMirror,int mineVersion) {
        this(seed,new SplittableRandom(seed^0x60192bL).nextInt(19,27),
                new SplittableRandom(seed^0xb064L).nextInt(7,12),plan,library,snowMirror,mineVersion);
    }
    ForestMap(long seed,int plan,ForestLibrary library,boolean snowMirror) {
        this(seed,plan,library,snowMirror,0);
    }

    public ForestMap(long seed) { this(seed,PLAN,ForestLibrary.bundled()); }
    ForestMap(long seed,int plan,ForestLibrary library) {
        this(seed,plan,library,false);
    }

    public ForestMap(long seed, int count, int loops) {
        this(seed,count,loops,PLAN,ForestLibrary.bundled(),false,0);
    }
    private ForestMap(long seed,int count,int loops,int plan,ForestLibrary library,boolean snowMirror,int mineVersion) {
        if (count < 8 || count > 30 || loops < 1 || loops > 12) throw new IllegalArgumentException();
        this.seed = seed;
        this.library=library;
        this.snowMirror=snowMirror;
        cursed=library!=null && library.pools.containsKey(CursedForest.GATE);
        lush=plan>=4;
        random = new SplittableRandom(seed);
        mine=mineVersion>0?new MinePlan(this,mineVersion):null;
        if(mine!=null) {
            sites=List.copyOf(mine.sites);
            links=List.copyOf(mine.links);
            camps=List.copyOf(mine.camps);
            interests=List.copyOf(mine.points);
            winter=null;
            Arrays.fill(wet,1);
            for(int p=0;p<elevation.length;p++) {
                elevation[p]=(byte)mine.walk(p);
                road[p]=mine.lane[p];
            }
            return;
        }
        landscape();
        sites = chooseSites(count);
        zones();
        links = roads(loops);
        if(snowMirror || cursed) courtyardRoads();
        var points=landmarks(plan==1 || cursed);
        // Keep the old random stream and guard IDs for previously generated terrain.
        camps = settlements(points,plan>=6);
        for(Camp c:camps) if(points.stream().noneMatch(pt->pt.pos==c.center)) points.add(new Point(Kind.CAMP,c.center,SIZE));
        interests=List.copyOf(points);
        winter=snowMirror && library.pools.containsKey(WinterBiomes.ARCH)?new WinterBiomes(this):null;
        plant();
    }

    // Stateless lattice samples keep terrain independent of road count and traversal order.
    private double sample(int x, int z, int channel) {
        long n = seed + x * 0x9e3779b97f4a7c15L + z * 0x632be59bd9b4e019L + channel * 0xd1b54a32d192ed03L;
        n = (n ^ (n >>> 30)) * 0xbf58476d1ce4e5b9L;
        n = (n ^ (n >>> 27)) * 0x94d049bb133111ebL;
        return ((n ^ (n >>> 31)) >>> 11) * 0x1.0p-52 - 1;
    }
    private static double mix(double a, double b, double t) { return a + (b - a) * t; }
    private static double fade(double t) { return t*t*(3-2*t); }
    double noise(double x, double z, double scale, int channel) {
        x /= scale; z /= scale;
        int u = (int)Math.floor(x), v = (int)Math.floor(z);
        double a = fade(x-u), b = fade(z-v);
        return mix(mix(sample(u,v,channel),sample(u+1,v,channel),a),
                   mix(sample(u,v+1,channel),sample(u+1,v+1,channel),a),b);
    }
    double fbm(double x, double z, double scale, int channel) {
        return .62*noise(x,z,scale,channel) + .27*noise(x,z,scale*.47,channel+1)
                + .11*noise(x,z,scale*.21,channel+2);
    }

    private void landscape() {
        for (int i=0; i<wet.length; i++) {
            int x=x(i), z=z(i);
            double u=x+34*fbm(x,z,85,1), v=z+22*fbm(x,z,67,4);
            double ridge=fbm(u,v,94,7), basin=fbm(u,v,58,10);
            double river=SIZE*.5 + 116*fbm(u,11,151,13) + 28*noise(u,7,58,16);
            double bank=Math.abs(v-river) - 8 - 4*noise(u,v,42,17);
            double shore=Math.min(bank, 54*(basin+.48) + 5*ridge);
            if(cursed) {
                // Drowned hollows between the ridges, with dry terraces at the two gates.
                double pool=fbm(u+39,v-61,42,426);
                shore=Math.min(shore,44*(pool+.41)+9*ridge);
            }
            // A wind-cut inland sea and a parallel alpine spine on opposite sides.
            double alpine=0;
            if(snowMirror) {
                double across=(seed&1)==0?u:SIZE-u;
                double along=v-SIZE*.5-50*sample(1,0,145);
                double coast=Math.hypot((across-62)/149,along/174);
                shore=Math.min(shore,(coast-1)*110+19*basin);
                double crest=across-469+68*noise(v,1,129,148);
                alpine=fade(1-Math.clamp(Math.hypot(crest/128,along/247),0,1));
            }
            // Keep the two ends dry without forcing the rest of the river into a straight band.
            shore=Math.max(shore, 63 - Math.min(z,SIZE-1-z));
            if(snowMirror || cursed) shore=Math.max(shore,96-Math.min(z,SIZE-1-z));
            wet[i]=(float)shore;
            double slope=fade(Math.clamp(shore/32, 0, 1));
            relief[i]=(float)(SEA+1 + slope*(10+13*ridge+3*fbm(x,z,23,20)
                    +alpine*(34+15*fbm(u,v,27,152))));
        }
    }

    private List<Site> chooseSites(int count) {
        var result=new ArrayList<Site>();
        result.add(new Site(4*random.nextInt(18,N-18), SIZE-44, 26, Habitat.MEADOW));
        result.add(new Site(4*random.nextInt(18,N-18), 44, 37, Habitat.PINE));
        for (int n=2; n<count; n++) {
            double best=-1;
            int chosen=-1;
            for (int k=0; k<90; k++) {
                int x=4*random.nextInt(11,N-10), z=4*random.nextInt(11,N-10);
                int i=index(x,z);
                if (wet[i] < 10) continue;
                double separation=Double.MAX_VALUE;
                for (Site site : result) separation=Math.min(separation, Math.hypot(x-site.x,z-site.z));
                double openness=fbm(x,z,68,23);
                int border=Math.min(Math.min(x,z),Math.min(SIZE-x,SIZE-z));
                double score=separation*(1+.45*openness) + Math.min(22,wet[i])*.4
                        - Math.max(0,78-border)*.95;
                if (score>best) { best=score; chosen=i; }
            }
            if (chosen<0) throw new IllegalStateException("No dry site for seed "+seed);
            int x=x(chosen), z=z(chosen);
            double moisture=fbm(x,z,87,26);
            Habitat biome=wet[chosen]<18 ? Habitat.MARSH : relief[chosen]>19 ? Habitat.RIDGE
                    : moisture>.32 ? Habitat.MUSHROOM : moisture<-.34 ? Habitat.PINE
                    : fbm(x,z,66,29)>0 ? Habitat.BIRCH : Habitat.MEADOW;
            result.add(new Site(x,z,random.nextInt(3,21),biome));
        }
        result.add(result.remove(1));
        if(lush) diversify(result);
        return List.copyOf(result);
    }

    // Give missing habitats a suitable site without moving any road node or consuming layout randomness.
    private void diversify(List<Site> sites) {
        int[] counts=new int[Habitat.values().length];
        for(var s:sites) counts[s.habitat.ordinal()]++;
        for(Habitat h:Habitat.values()) {
            if(counts[h.ordinal()]!=0) continue;
            int pick=-1;
            double best=Double.NEGATIVE_INFINITY;
            for(int i=1;i<sites.size()-1;i++) {
                Site s=sites.get(i);
                if(counts[s.habitat.ordinal()]<2) continue;
                int p=index(s.x,s.z);
                double score=switch(h) {
                    case MARSH -> -wet[p];
                    case RIDGE -> relief[p];
                    case MUSHROOM -> fbm(s.x,s.z,87,26);
                    default -> fbm(s.x,s.z,66,29);
                };
                if(score>best) { pick=i; best=score; }
            }
            Site s=sites.get(pick);
            counts[s.habitat.ordinal()]--;
            sites.set(pick,new Site(s.x,s.z,s.radius,h));
            counts[h.ordinal()]++;
        }
    }

    double patch(int p) { return noise(x(p),z(p),8,105)+.48*noise(x(p),z(p),19,108); }
    double shore(int p) { return wet[p]; }

    private void zones() {
        for (int i=0; i<wet.length; i++) {
            int x=x(i), z=z(i);
            double dx=fbm(x,z,51,32), dz=fbm(x,z,55,35);
            double best=Double.MAX_VALUE, edge=17+34*fbm(x,z,69,51);
            for (int j=0; j<sites.size(); j++) {
                Site s=sites.get(j);
                double a=x-s.x, b=z-s.z;
                double d=(a+24*dx)*(a+24*dx)+(b+24*dz)*(b+24*dz);
                if (d<best) { best=d; region[i]=(byte)j; }
                if (Math.abs(a)<75 && Math.abs(b)<75) {
                    double shape=Math.hypot(a+10*dx,b+10*dz)-s.radius;
                    edge=Math.min(edge,shape);
                }
            }
            wild[i]=(float)(Math.min(64,edge)+9*fbm(x,z,19,38));
            Site s=sites.get(region[i]);
            double core=fade(Math.clamp((Math.hypot(x-s.x,z-s.z)-8)/16,0,1));
            double y=mix(relief[index(s.x,s.z)],relief[i],core);
            elevation[i]=(byte)(water(i) ? SEA-1-Math.min(3,(int)(-wet[i]/2))
                    : Math.max(SEA+1, Math.round(y)));
        }
        if(snowMirror || cursed) {
            var s=entrance();
            int level=height(index(s.x,s.z));
            for(int dz=-42;dz<=42;dz++) for(int dx=-42;dx<=42;dx++) {
                int p=index(s.x+dx,s.z+dz);
                int margin=Math.max(0,Math.max(Math.abs(dx),Math.abs(dz))-26);
                elevation[p]=(byte)Math.clamp(height(p),level-margin,level+margin);
            }
        }
        if(cursed) {
            var s=boss();
            int level=height(index(s.x,s.z));
            for(int dz=-38;dz<=38;dz++) for(int dx=-38;dx<=38;dx++) {
                int p=index(s.x+dx,s.z+dz);
                int margin=Math.max(0,Math.max(Math.abs(dx),Math.abs(dz))-16);
                elevation[p]=(byte)Math.clamp(height(p),level-margin,level+margin);
            }
        }
        // A distance transform limits grade to a block per step, including both ends of bridges.
        for (int i=0;i<wet.length;i++) {
            if (x(i)>0) lower(i,i-1);
            if (z(i)>0) lower(i,i-SIZE);
        }
        for (int i=wet.length-1;i>=0;i--) {
            if (x(i)<SIZE-1) lower(i,i+1);
            if (z(i)<SIZE-1) lower(i,i+SIZE);
        }
    }
    private void courtyardRoads() {
        // The ring catches incoming paths at any angle. Only the nave and courtyard are through roads.
        var s=entrance();
        int radius=cursed?21:26;
        for(int dz=-radius;dz<=radius;dz++) for(int dx=-radius;dx<=radius;dx++) {
            int p=index(s.x+dx,s.z+dz);
            int r=Math.max(Math.abs(dx),Math.abs(dz));
            road[p]=(byte)(Math.abs(dx)<=2?2:Math.abs(dz)<=1 || r>=radius-2?1:0);
            wild[p]=-1;
        }
    }
    private void lower(int i,int neighbor) {
        int y=water(neighbor)?SEA+1:height(neighbor);
        if (height(i)>y+1) elevation[i]=(byte)(y+1);
    }

    private record Edge(int a,int b,double length) {}
    private static double[][] distances(int n,List<Edge> edges) {
        double[][] d=new double[n][n];
        for (int i=0;i<n;i++) {
            Arrays.fill(d[i],Double.POSITIVE_INFINITY);
            d[i][i]=0;
        }
        for (Edge e:edges) d[e.a][e.b]=d[e.b][e.a]=e.length;
        for (int k=0;k<n;k++) for (int i=0;i<n;i++) for (int j=0;j<n;j++)
            d[i][j]=Math.min(d[i][j],d[i][k]+d[k][j]);
        return d;
    }
    private static int side(Site a,Site b,Site c) {
        return Integer.signum((b.x-a.x)*(c.z-a.z)-(b.z-a.z)*(c.x-a.x));
    }
    private boolean crosses(Edge e,Edge f) {
        Site a=sites.get(e.a), b=sites.get(e.b), c=sites.get(f.a), d=sites.get(f.b);
        return side(a,b,c)*side(a,b,d)<0 && side(c,d,a)*side(c,d,b)<0;
    }
    private List<Link> roads(int loops) {
        int n=sites.size();
        var candidates=new ArrayList<Edge>();
        for (int a=0;a<n;a++) for (int b=a+1;b<n;b++)
            candidates.add(new Edge(a,b,sites.get(a).distance(sites.get(b))));
        candidates.sort(Comparator.comparingDouble(Edge::length));
        var edges=new ArrayList<Edge>();
        int[] group=new int[n], degree=new int[n];
        for (int i=0;i<n;i++) group[i]=i;
        // Connect the boss clearing only once so an optional route never requires crossing it.
        for (Edge e:candidates) {
            if (e.b==n-1 && degree[n-1]!=0) continue;
            int left=group[e.a], right=group[e.b];
            if (left==right) continue;
            for (int i=0;i<n;i++) if (group[i]==right) group[i]=left;
            edges.add(e);
            degree[e.a]++; degree[e.b]++;
        }
        candidates.removeAll(edges);
        candidates.removeIf(e->e.b==n-1);
        // Prefer short connections that remove long detours. Leave some one-way branches.
        double[][] d=distances(n,edges);
        for (int k=0;k<loops;k++) {
            double best=-1;
            Edge choice=null;
            for (Edge e:candidates) {
                double score=d[e.a][e.b]/(e.length*e.length);
                if (degree[e.a]>=3 || degree[e.b]>=3) score*=.45;
                if (e.a==0) score*=.4;
                for (Edge f:edges) if (crosses(e,f)) score*=.05;
                if (score>best) { best=score; choice=e; }
            }
            candidates.remove(choice);
            edges.add(choice);
            degree[choice.a]++; degree[choice.b]++;
            d=distances(n,edges);
        }
        boolean[] main=new boolean[edges.size()];
        for (int a=0;a!=n-1;) {
            int next=-1;
            for (int j=0;j<edges.size();j++) {
                Edge e=edges.get(j);
                int b=a==e.a ? e.b : a==e.b ? e.a : -1;
                if (b>=0 && Math.abs(d[a][n-1]-e.length-d[b][n-1])<1e-6) {
                    main[j]=true;
                    next=b;
                    break;
                }
            }
            if (next<0) throw new IllegalStateException("Disconnected road network");
            a=next;
        }
        var links=new ArrayList<Link>();
        for (int j=0;j<edges.size();j++) {
            Edge e=edges.get(j);
            int[] route=route(sites.get(e.a),sites.get(e.b));
            paint(route,main[j]);
            links.add(new Link(e.a,e.b,main[j],route));
        }
        return List.copyOf(links);
    }

    private record Step(int cell,double cost,double estimate) {}
    private static int block(int cell) { return index(cell%N*GRID,cell/N*GRID); }
    private int[] route(Site a,Site b) {
        int start=a.x/GRID+a.z/GRID*N, end=b.x/GRID+b.z/GRID*N;
        var queue=new PriorityQueue<>(Comparator.comparingDouble(Step::estimate).thenComparingInt(Step::cell));
        double[] costs=new double[N*N];
        Arrays.fill(costs,Double.POSITIVE_INFINITY);
        int[] prev=new int[N*N];
        costs[start]=0;
        queue.add(new Step(start,0,0));
        while (!queue.isEmpty()) {
            Step current=queue.remove();
            int c=current.cell, i=block(c);
            if (current.cost>costs[c]) continue;
            if (c==end) {
                int length=1;
                for (int at=end;at!=start;at=prev[at]) length++;
                int[] path=new int[length];
                for (int at=end;length>0;at=prev[at]) path[--length]=block(at);
                return path;
            }
            for (int k=0;k<8;k++) {
                int u=c%N+DX[k], v=c/N+DZ[k];
                if (u<2 || v<2 || u>=N-2 || v>=N-2) continue;
                int next=u+v*N, j=block(next);
                double length=DX[k]*DZ[k]==0 ? 1 : Math.sqrt(2);
                double factor=1.3+.52*fbm(x(j),z(j),37,41);
                if (water(j) || water((i+j)/2)) factor+=2.1;
                if (road(j)>0 && wild[j]>-8) factor+=2;
                int grade=Math.abs((water(i)?SEA+1:height(i))-(water(j)?SEA+1:height(j)));
                double cost=current.cost+length*factor+.22*grade;
                if (cost>=costs[next]) continue;
                costs[next]=cost;
                prev[next]=c;
                queue.add(new Step(next,cost,cost+.77*Math.hypot(u-end%N,v-end/N)));
            }
        }
        throw new IllegalStateException("Unreachable site");
    }

    // Round the grid turns and lay a continuous strip of full-height walkable blocks.
    private void paint(int[] path,boolean main) {
        for (int k=0;k<path.length;k++) {
            int a=path[Math.max(k-1,0)], b=path[k], c=path[Math.min(k+1,path.length-1)];
            for (int t=0;t<10;t++) {
                double f=t/10., p=.5*(1-f)*(1-f), q=.5*f*f;
                double u=p*x(a)+(1-p-q)*x(b)+q*x(c), v=p*z(a)+(1-p-q)*z(b)+q*z(c);
                double bend=noise(u,v,17,44)*2.8*Math.min(1,Math.min(k,path.length-1-k)/3.);
                double cx=u+bend*(z(c)-z(a))/8, cz=v-bend*(x(c)-x(a))/8;
                double r=(main?3.0:1.95)+.42*noise(cx,cz,10,45);
                for (int z=(int)(cz-r);z<=cz+r;z++) for (int x=(int)(cx-r);x<=cx+r;x++) {
                    if ((x-cx)*(x-cx)+(z-cz)*(z-cz)>r*r) continue;
                    int i=index(x,z);
                    road[i]=(byte)Math.max(road[i],main?2:1);
                }
            }
        }
    }

    public enum Species {
        CRICKET("endless:round_cricket"), BOAT_DOG("endless:boat_dog"), HUSK("minecraft:husk"), VINDICATOR("minecraft:vindicator"),
        SKELETON("minecraft:skeleton"), STRAY("minecraft:stray"), WITHER_SKELETON("minecraft:wither_skeleton");
        public final String entity;
        Species(String entity) { this.entity=entity; }
    }
    public record Guard(int id,int pos,Species species,int lift) {
        public Guard(int id,int pos,Species species) { this(id,pos,species,0); }
    }
    public record Camp(int center,List<Guard> guards,List<Integer> chests) {
        public boolean unlocked(java.util.function.IntPredicate defeated) {
            return !guards.isEmpty() && guards.stream().allMatch(g->defeated.test(g.id));
        }
    }

    // Place groups relative to the terrain and trails, independently of the road graph.
    private static final int[] STEPS={1,-1,SIZE,-SIZE};

    private record Plan(Kind kind,Feature feature) {}
    private static void draw(List<Plan> plans,SplittableRandom r,Kind kind,int count,Feature... pool) {
        for(int i=0;i<count;i++) {
            int j=r.nextInt(i,pool.length);
            Feature f=pool[j]; pool[j]=pool[i]; pool[i]=f;
            plans.add(new Plan(kind,f));
        }
    }
    private static List<Plan> plan(SplittableRandom r,boolean classic) {
        var result=new ArrayList<Plan>();
        result.add(new Plan(Kind.REST,!classic && r.nextInt(3)==0?Feature.SMITH:Feature.BASIC));
        result.add(new Plan(Kind.TRADER,Feature.BASIC));
        int caches=r.nextInt(3,7), buildings=r.nextInt(7,12), springs=r.nextInt(3);
        if(!classic) {
            draw(result,r,Kind.CAMP,r.nextInt(3,6),Feature.FRUIT,Feature.BEACH,Feature.HOLLOW,Feature.CAPS,Feature.BANYAN);
            draw(result,r,Kind.TRAIL,r.nextInt(3,6),Feature.WALK,Feature.BOUNCE,Feature.FALLS,Feature.WIND,Feature.TUNNEL);
            int special=Math.min(5,caches);
            draw(result,r,Kind.TREASURE,special,Feature.NEST,Feature.WELL,Feature.SPLIT,Feature.CELLAR,Feature.WRECK);
            caches-=special;
            special=r.nextInt(5,8);
            draw(result,r,Kind.CABIN,special,Feature.POST,Feature.MILL,Feature.APIARY,Feature.RESIN,Feature.KILNS,Feature.FISH,Feature.LOOKOUT,Feature.GLASSHOUSE);
            buildings-=special;
            if(r.nextBoolean()) result.add(new Plan(Kind.EVENT,Feature.RAIN));
            switch(r.nextInt(5)) {
                case 0 -> { result.add(new Plan(Kind.CABIN,Feature.TREEHOUSE)); buildings--; }
                case 1 -> result.add(new Plan(Kind.EVENT,Feature.FLOWER));
                case 2 -> result.add(new Plan(Kind.EVENT,Feature.BELL));
            }
        }
        for(int j=0;j<caches;j++) result.add(new Plan(Kind.TREASURE,Feature.BASIC));
        for(int j=0;j<buildings;j++) result.add(new Plan(switch(j%3) {
            case 0->Kind.CABIN; case 1->Kind.STOREHOUSE; default->Kind.RUIN;
        },Feature.BASIC));
        for(int j=0;j<springs;j++) result.add(new Plan(Kind.SPRING,Feature.BASIC));
        return result;
    }
    private void themedCamp(Point pt,List<Camp> groups,int first) {
        var guards=new ArrayList<Guard>();
        var chests=pt.feature==Feature.BANYAN?List.of(pt.pos,pt.at(0,-3)):List.of(pt.pos);
        for(int k=0;k<6;k++) {
            int side=k%2==0?-1:1;
            int z=(k/2-1)*5;
            int p=pt.feature==Feature.CAPS?pt.at(6*side,z):
                    pt.at((sample(pt.pos,k,88)>0?7:6)*side,z+(int)Math.round(sample(pt.pos,k,89)*1.5));
            boolean dog=pt.feature==Feature.BEACH || pt.feature==Feature.BANYAN && side==1;
            guards.add(new Guard(first+k,p,dog?Species.BOAT_DOG:Species.CRICKET,
                    pt.feature==Feature.CAPS?2+k/2:0));
        }
        groups.add(new Camp(pt.pos,List.copyOf(guards),chests));
    }
    private ArrayList<Point> landmarks(boolean classic) {
        var rng=random.split();
        var places=new ArrayList<Point>();
        // Road frontage is measured on dry ground, so a point on the opposite bank needs a bridge.
        int[] steps=new int[road.length], queue=new int[road.length];
        Arrays.fill(steps,-1);
        int n=0;
        for(int i=0;i<road.length;i++) if(road(i)>0) {
            queue[n++]=i;
            steps[i]=0;
        }
        for(int k=0;k<n;k++) {
            int p=queue[k];
            if(steps[p]>=66 || x(p)==0 || x(p)==SIZE-1 || z(p)==0 || z(p)==SIZE-1) continue;
            for(int d:STEPS) if(steps[p+d]<0 && !water(p+d)) {
                steps[p+d]=steps[p]+1;
                queue[n++]=p+d;
            }
        }
        for(Plan entry:plan(rng,classic)) {
            Kind kind=entry.kind;
            boolean hidden=kind==Kind.TREASURE;
            Point best=null;
            double score=Double.NEGATIVE_INFINITY;
            for(int t=0;t<6000;t++) {
                int p=queue[rng.nextInt(n)];
                int range=steps[p];
                if(range<(hidden?23:15) || range>(hidden?51:32)
                        || x(p)<36 || z(p)<36 || x(p)>=SIZE-36 || z(p)>=SIZE-36) continue;
                int front=0;
                for(int d:STEPS) {
                    int len=0;
                    while(len<=range && !water(p+d*len) && steps[p+d*len]==range-len) len++;
                    if(len>=(hidden?1:10) && (front==0 || rng.nextBoolean())) front=d;
                }
                if(front==0) continue;
                double space=Math.min(distance(p,index(entrance().x,entrance().z)),distance(p,index(boss().x,boss().z)));
                for(Point other:places) space=Math.min(space,distance(p,other.pos));
                if(space<55 || wet[p]<6) continue;
                double value=kind==Kind.REST ? -distance(p,index(SIZE/2,SIZE/2))+rng.nextDouble(24)
                        : Math.min(space,106)+rng.nextDouble(50);
                if(entry.feature.waterside()) value-=Math.min(50,wet[p])*3.5;
                if(entry.feature==Feature.LOOKOUT) value+=height(p)*2.5;
                if(entry.feature==Feature.CAPS && habitat(p)==Habitat.MUSHROOM) value+=50;
                if(value<=score || !suitable(p,hidden && entry.feature==Feature.BASIC)) continue;
                score=value;
                best=new Point(kind,p,front,entry.feature);
            }
            if(best==null) throw new IllegalStateException("No frontage for "+kind+" in "+seed);
            places.add(best);
            prepare(best,steps);
        }
        for(Point pt:places) if(pt.kind==Kind.TRAIL) {
            int end=pt.at(0,-7), best=-1;
            double shortest=Double.MAX_VALUE;
            for(int i=0;i<n && steps[queue[i]]==0;i++) {
                int q=queue[i];
                double d=distance(q,end);
                if(d>112 || d>=shortest || distance(q,pt.pos)<d+2 || !dryPath(q,end)) continue;
                best=q;
                shortest=d;
            }
            if(best>=0) clearApproach(end,best);
        }
        return places;
    }

    private boolean suitable(int center,boolean hidden) {
        int r=hidden?4:9;
        for(int dz=-r;dz<=r;dz++) for(int dx=-r;dx<=r;dx++) {
            int p=center+dz*SIZE+dx;
            if(water(p) || road(p)!=0 || Math.abs(height(center)-height(p))>6) return false;
        }
        return true;
    }

    private void prepare(Point point,int[] steps) {
        int center=point.pos, radius=point.kind==Kind.TREASURE && point.feature==Feature.BASIC?2:7;
        int y=height(center);
        // Respect the waterline and the one-block grade at all four edges of the foundation.
        for(int dz=-32;dz<=32;dz++) for(int dx=-32;dx<=32;dx++) {
            int p=center+dz*SIZE+dx;
            if(water(p)) y=Math.min(y,SEA+1+Math.max(0,Math.max(Math.abs(dx),Math.abs(dz))-radius));
        }
        for(int dz=-32;dz<=32;dz++) for(int dx=-32;dx<=32;dx++) {
            int p=center+dz*SIZE+dx;
            int margin=Math.max(0,Math.max(Math.abs(dx),Math.abs(dz))-radius);
            if(!water(p)) elevation[p]=(byte)Math.clamp(height(p),y-margin,y+margin);
            double edge=Math.hypot(dx,dz)-radius-8+3*noise(x(p),z(p),11,61);
            wild[p]=(float)Math.min(wild[p],edge);
        }
        int p=center;
        while(steps[p]>0) {
            int next=p;
            if(steps[p+point.forward]==steps[p]-1) next=p+point.forward;
            else for(int d:STEPS) if(steps[p+d]==steps[p]-1) { next=p+d; break; }
            if(next==p) throw new IllegalStateException("Lost path to road");
            clearApproach(p,next);
            if(point.kind!=Kind.TREASURE && distance(center,p)>8) {
                for(int d:STEPS) if(!water(p+d) && road[p+d]==0) road[p+d]=1;
                if(road[p]==0) road[p]=1;
            }
            p=next;
        }
    }

    private List<Camp> settlements(List<Point> landmarks,boolean compact) {
        var rng=random.split();
        var groups=new ArrayList<Camp>();
        int desired=rng.nextInt(16,23);
        int next=0;
        for(Point pt:landmarks) if(pt.kind==Kind.CAMP) {
            themedCamp(pt,groups,next);
            next+=6;
        }
        for(int attempt=0;attempt<desired*100 && groups.size()<desired;attempt++) {
            Link link=links.get(rng.nextInt(links.size()));
            int anchor=link.path[rng.nextInt(link.path.length)];
            double angle=rng.nextDouble(2*Math.PI);
            int distance=rng.nextInt(8,39);
            int x=x(anchor)+(int)Math.round(distance*Math.cos(angle));
            int z=z(anchor)+(int)Math.round(distance*Math.sin(angle));
            if(x<35 || z<35 || x>=SIZE-35 || z>=SIZE-35) continue;
            if(Math.hypot(x-entrance().x,z-entrance().z)<65 || Math.hypot(x-boss().x,z-boss().z)<54) continue;
            int center=index(x,z);
            if(wet[center]<5 || road(center)!=0 || !dryPath(center,anchor)) continue;
            if(groups.stream().anyMatch(c->distance(c.center,center)<60)) continue;
            if(landmarks.stream().anyMatch(p->distance(p.pos,center)<(p.hasLoot()?57:72))) continue;
            int count=rng.nextInt(3,10);
            int boxes=count>=7 && rng.nextBoolean()?2:1;
            var points=new ArrayList<Integer>();
            points.add(center);
            // The whole group defends every chest, including a second cache.
            int radius=compact?10:rng.nextInt(boxes==2?18:15,24);
            for(int k=0;k<200 && points.size()<boxes+count;k++) {
                double a=rng.nextDouble(2*Math.PI);
                double r=compact ? (points.size()<boxes?rng.nextDouble(4,7):rng.nextDouble(3,radius))
                        : rng.nextDouble(points.size()<boxes?12:8,radius);
                int i=index(x+(int)Math.round(Math.cos(a)*r),z+(int)Math.round(Math.sin(a)*r));
                if(wet[i]<2 || Math.abs(height(i)-height(center))>5 || !dryPath(i,center)) continue;
                if(points.size()<boxes && road(i)!=0) continue;
                boolean free=true;
                for(int j=0;j<points.size();j++) {
                    double gap=distance(points.get(j),i);
                    if(compact ? gap<3 || j<boxes && gap>10 : gap<(j<boxes?8:6)) { free=false; break; }
                }
                if(free) points.add(i);
            }
            if(points.size()<boxes+3) continue;
            var guards=new ArrayList<Guard>();
            boolean swarm=rng.nextBoolean();
            for(int k=boxes;k<points.size();k++) {
                Species species=rng.nextDouble()<(swarm?.85:.3)?Species.CRICKET:Species.HUSK;
                if(k==boxes && boxes==2) species=Species.VINDICATOR;
                if(cursed) species=k==boxes && boxes==2 ? Species.WITHER_SKELETON
                        : (k+center)%3==0 ? Species.STRAY : (k+center)%3==1 ? Species.SKELETON : Species.HUSK;
                guards.add(new Guard(next++,points.get(k),species));
            }
            groups.add(new Camp(center,List.copyOf(guards),List.copyOf(points.subList(0,boxes))));
            clearApproach(center,anchor);
            for(int p:points) {
                clearApproach(center,p);
                for(int dz=-11;dz<=11;dz++) for(int dx=-11;dx<=11;dx++) {
                    int i=p+dz*SIZE+dx;
                    double edge=Math.hypot(dx,dz)-9+3*noise(x(i),z(i),9,55);
                    wild[i]=(float)Math.min(wild[i],edge);
                }
            }
        }
        return List.copyOf(groups);
    }
    private static double distance(int a,int b) {
        return Math.hypot(x(a)-x(b),z(a)-z(b));
    }
    // Leave narrow gaps through the undergrowth. Do not pave them like another road.
    private void clearApproach(int a,int b) {
        int steps=Math.max(1,(int)Math.ceil(distance(a,b)*2));
        for(int k=0;k<=steps;k++) {
            double t=(double)k/steps;
            int p=index((int)Math.round(mix(x(a),x(b),t)),(int)Math.round(mix(z(a),z(b),t)));
            for(int dz=-3;dz<=3;dz++) for(int dx=-3;dx<=3;dx++) {
                int i=p+dx+dz*SIZE;
                wild[i]=Math.min(wild[i],1);
            }
        }
    }
    private boolean dryPath(int a,int b) {
        int steps=Math.max(1,(int)Math.ceil(distance(a,b)*2));
        for(int k=0;k<=steps;k++) {
            double t=(double)k/steps;
            int i=index((int)Math.round(mix(x(a),x(b),t)),(int)Math.round(mix(z(a),z(b),t)));
            if(water(i) && !bridge(i)) return false;
        }
        return true;
    }
    private void plant() {
        for (int k=0;k<SIZE*SIZE/6;k++) {
            int margin=lush?8:4;
            int x=random.nextInt(margin,SIZE-margin), z=random.nextInt(margin,SIZE-margin), i=index(x,z);
            if (water(i) || wild[i]<2) continue;
            double density=fbm(x,z,35,46)+Math.min(.45,wild[i]/45.);
            if(lush) {
                if(winter!=null) {
                    switch(winter.region[i]) {
                        case CLIFF,SEA_ICE -> { continue; }
                        case SHORE -> { if(wet[i]<3 || random.nextDouble()>.18) continue; }
                        case TUNDRA -> { if(random.nextDouble()>.29) continue; }
                        case RIME,BLOSSOM -> density+=.15;
                        default -> {}
                    }
                } else if(snowMirror && (height(i)>=26 || wet[i]<4)) continue;
                var h=treeHabitat(i);
                density+=switch(h) {
                    case PINE -> .28;
                    case MARSH -> wet[i]<9?.35:.04;
                    case MEADOW,RIDGE -> -.18;
                    default -> 0;
                };
                if(density<random.nextDouble(-.5,.6)) continue;
                if(library!=null) {
                    var pool=library.trees[h.ordinal()];
                    if(pool.density()<1 && random.nextDouble()>=pool.density()) continue;
                    if(!roomForTree(x,z,pool.spacing())) continue;
                    trees[i]=(byte)treePiece(i).height();
                    continue;
                }
                int space=switch(h) {
                    case BIRCH -> 4;
                    case MUSHROOM -> 5;
                    default -> 6;
                };
                if(!roomForTree(x,z,space)) continue;
                trees[i]=(byte)switch(h) {
                    case MEADOW -> random.nextInt(6,11);
                    case BIRCH -> random.nextInt(10,18);
                    case PINE -> random.nextInt(15,26);
                    case MUSHROOM -> random.nextInt(6,15);
                    case MARSH -> random.nextInt(8,13);
                    case RIDGE -> random.nextInt(6,12);
                };
                continue;
            }
            if (density<random.nextDouble(-.5,.6)) continue;
            if (!roomForTree(x,z,3)) continue;
            trees[i]=(byte)(random.nextInt(4,8)+(habitat(i)==Habitat.PINE?3:0));
        }
    }
    Habitat treeHabitat(int p) {
        if(winter!=null) return winter.region[p].trees;
        return snowMirror ? Habitat.PINE : habitat(p);
    }
    ForestLibrary.Piece treePiece(int p) {
        return library.trees[treeHabitat(p).ordinal()].pick(ForestBlocks.hash(seed^0xbc44L,x(p),z(p)));
    }
    private boolean roomForTree(int x,int z,int space) {
        if(library!=null) {
            if(x<space || z<space || x>=SIZE-space || z>=SIZE-space) return false;
            for(int dz=-3;dz<=3;dz++) for(int dx=-3;dx<=3;dx++) if(road[index(x+dx,z+dz)]!=0) return false;
        }
        for (int dz=-space;dz<=space;dz++) for (int dx=-space;dx<=space;dx++) {
            int i=index(x+dx,z+dz);
            if (trees[i]!=0 || (road[i]!=0 && Math.abs(dx)<=3 && Math.abs(dz)<=3)) return false;
        }
        return true;
    }
}
