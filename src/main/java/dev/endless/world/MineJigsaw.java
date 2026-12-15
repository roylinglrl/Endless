package dev.endless.world;

import java.io.IOException;
import java.util.*;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestLibrary.*;
import static dev.endless.world.MinePlan.*;

/** Fit schematic sockets to the ordered haulage route. A socket is two blocks
 * above deck, facing out of the piece. Adjacent sockets meet face to face. */
final class MineJigsaw {
    static final Set<String> POOLS=Set.of("headframe","portal","siding","gallery","end_gallery","upper_drift","shoring",
            "sites/camp","sites/rest","sites/trader","sites/cabin","sites/storehouse","sites/treasure","sites/spring",
            "rail/tunnel","rail/straight","rail/bridge","rail/ramp","rail/bend","rail/junction","rail/joint",
            "walk/deck","walk/edge","walk/lamp","walk/anchor","walk/lower","walk/beam","walk/grate","walk/step");
    private static final int[] DIR={-SIZE,1,SIZE,-1};
    private record Socket(int x,int y,int z,int face) {}
    private record Span(Piece piece,Socket start,Socket end,Socket branch) {
        int steps() { return start.z-end.z+end.x-start.x; }
    }
    private static int facing(int id,List<String> extra) {
        if(id<ForestBlocks.count()) return -1;
        String name=extra.get(id-ForestBlocks.count());
        if(!name.startsWith("minecraft:jigsaw")) return -1;
        for(int i=0;i<4;i++) if(name.contains("orientation="+List.of("north","east","south","west").get(i)+"_")) return i;
        return 4;
    }
    static boolean marker(int id,List<String> extra) { return facing(id,extra)>=0; }

    static void validate(String key,Piece piece,List<String> extra) throws IOException {
        int maxX=4,maxZ=4,height=9;
        switch(key) {
            case "gallery","end_gallery" -> {maxX=36;maxZ=7;height=19;}
            case "upper_drift" -> {maxX=2;maxZ=37;height=7;}
            case "headframe" -> {maxX=10;maxZ=6;height=32;}
            case "portal" -> {maxX=3;maxZ=5;height=6;}
            case "siding" -> {maxX=6;maxZ=3;}
            case "shoring" -> {maxZ=0;height=7;}
            case "rail/joint" -> {maxX=1;maxZ=0;height=5;}
            case "sites/camp" -> {maxX=2;maxZ=2;}
            default -> {
                if(key.startsWith("walk/")) {maxX=0;maxZ=0;height=4;}
                else if(key.startsWith("rail/")) {maxX=31;maxZ=31;height=7;}
            }
        }
        for(var c:piece.columns()) {
            if(Math.abs(c.x())>maxX || Math.abs(c.z())>maxZ || c.bottom()<0 || piece.height()>height)
                throw new IOException("Outside "+key+" footprint");
            if(key.startsWith("walk/") && (c.bottom()!=0 || c.states()[0]<=0))
                throw new IOException("Missing walkway floor");
            if(!key.startsWith("rail/") || key.equals("rail/joint"))
                for(int id:c.states()) if(marker(id,extra)) throw new IOException("Unexpected rail socket");
        }
        if(key.startsWith("rail/") && !key.equals("rail/joint")) sockets(key,piece,extra);
    }
    private static Span sockets(String key,Piece piece,List<String> extra) throws IOException {
        Socket a=null,b=null,side=null;
        boolean junction=key.equals("rail/junction");
        boolean bend=key.equals("rail/bend"),ramp=key.equals("rail/ramp");
        for(var c:piece.columns()) for(int k=0;k<c.states().length;k++) {
            int dir=facing(c.states()[k],extra);
            if(dir<0) continue;
            Socket s=new Socket(c.x(),c.bottom()+k,c.z(),dir);
            if(dir==2 && a==null) a=s;
            else if(junction && dir==1 && side==null) side=s;
            else if(dir==(bend?1:0) && b==null) b=s;
            else throw new IOException("Wrong or duplicate jigsaw orientation");
        }
        if(a==null || b==null || a.y!=2 || b.y!=(ramp?3:2) || a.z<=b.z ||
                (bend ? b.x<=a.x : a.x!=b.x) || ramp && a.z-b.z!=1)
            throw new IOException("Invalid jigsaw pair for "+key);
        if(junction && (side==null || side.x!=a.x+3 || side.y!=2 || side.z>=a.z || side.z<=b.z))
            throw new IOException("Expected east socket three blocks off the main line");
        int radius=key.equals("rail/bridge")?2:3;
        for(var c:piece.columns()) {
            boolean incoming=Math.abs(c.x()-a.x)<=radius && c.z()<=a.z && c.z()>=b.z-(bend?radius:0);
            boolean outgoing=bend && Math.abs(c.z()-b.z)<=radius && c.x()>=a.x && c.x()<=b.x;
            if(!incoming && !outgoing) throw new IOException("Outside rail span");
        }
        return new Span(piece,a,b,side);
    }

    private record Match(Span span,int origin,int turn) {}
    private final Map<String,List<Span>> spans=new HashMap<>();
    private final MinePlan plan;
    private final int[] route;
    private final BitSet taken=new BitSet();
    private final SplittableRandom random;
    final List<ForestLayout.Placement> placements=new ArrayList<>();

    MineJigsaw(MinePlan plan) {
        this.plan=plan;
        var library=plan.map.library;
        random=new SplittableRandom(plan.map.seed^0xad7ca714L);
        int[] path=new int[SIZE*3];
        int len=0;
        for(Link link:plan.links) if(link.main()) for(int p:link.path()) {
            if(z(p)>END+9 && (len==0 || path[len-1]!=p)) path[len++]=p;
        }
        route=Arrays.copyOf(path,len);
        for(String key:List.of("rail/bend","rail/ramp","rail/junction","rail/tunnel","rail/bridge","rail/straight")) {
            var parts=new ArrayList<Span>();
            for(var piece:library.pools.get(key).entries()) {
                try { parts.add(sockets(key,piece,library.extra)); }
                catch(IOException ex) { throw new IllegalArgumentException(key,ex); }
            }
            spans.put(key,parts);
        }
        // Reserve elbows and changes of grade before fitting variable-length straight sections.
        for(String key:List.of("rail/bend","rail/ramp","rail/junction")) for(int i=0;i<len;i++)
            if(!taken.get(i)) fit(i,key);
        for(int i=0;i<len;i++) if(!taken.get(i)) {
            int p=route[i];
            if(!fit(i,kind(p))) {
                var joint=library.pools.get("rail/joint").pick(random.nextInt(Integer.MAX_VALUE));
                placements.add(new ForestLayout.Placement(joint,p,plan.walk(p),plan.axis[p]==EW?1:0,true));
            }
        }
    }
    private String kind(int p) {
        return plan.bridge.get(p)?"rail/bridge":plan.roof[p]<=plan.walk(p)+6?"rail/tunnel":"rail/straight";
    }
    private boolean fit(int i,String key) {
        Match choice=null;
        int total=0;
        for(var span:spans.get(key)) {
            int last=i+span.steps();
            int reserved=taken.nextSetBit(i);
            if(last>=route.length || reserved>=0 && reserved<=last) continue;
            boolean bend=span.end.face==1,ramp=span.end.y>span.start.y;
            int step=route[i+1]-route[i];
            int dir=0;
            while(dir<4 && DIR[dir]!=step) dir++;
            if(dir==4) continue;
            int leg=span.start.z-span.end.z;
            int turn=dir;
            int at=route[i];
            if(span.branch!=null) {
                // The side socket must face the doorway of a real cache alcove.
                int crossing=route[i+span.start.z-span.branch.z];
                int across=DIR[(dir+1)%4];
                boolean joined=false;
                for(Point site:plan.points) if(site.kind()==Kind.CABIN && Math.abs(site.pos()-crossing)==7*Math.abs(across)
                        && plan.walk(site.pos())==plan.walk(crossing)
                        && site.pos()+7*site.forward()==crossing) {
                    if(site.forward()==across) turn+=4;
                    joined=true;
                    break;
                }
                if(!joined) continue;
            }
            if(bend) {
                int exit=route[last]-route[last-1];
                if(exit==DIR[(dir+3)%4]) turn+=4;
                else if(exit!=DIR[(dir+1)%4]) continue;
            }
            if(ramp) {
                int dy=plan.walk(route[last])-plan.walk(at);
                if(Math.abs(dy)!=1) continue;
                if(dy<0) { at=route[last]; turn=(dir+2)%4; }
            }
            boolean fits=true;
            for(int j=i;j<=last;j++) {
                int p=route[j];
                if(!ramp && plan.walk(p)!=plan.walk(at) || !bend && !ramp && span.branch==null && !key.equals(kind(p))
                        || j>i && p-route[j-1]!=(j-i<=leg?step:route[last]-route[last-1])
                        || (plan.axis[p]>=NE)!=(bend && j==i+leg)) {fits=false;break;}
            }
            if(!fits) continue;
            total+=span.piece.weight();
            if(random.nextInt(total)<span.piece.weight()) choice=new Match(span,at,turn);
        }
        if(choice==null) return false;
        var s=choice.span;
        int across=DIR[(choice.turn+1)%4]*(choice.turn>=4?-1:1);
        int center=choice.origin-s.start.x*across+s.start.z*DIR[choice.turn%4];
        placements.add(new ForestLayout.Placement(s.piece,center,plan.walk(choice.origin),choice.turn,true));
        taken.set(i,i+s.steps()+1);
        return true;
    }
}
