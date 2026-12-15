package dev.endless.world;

import java.util.ArrayList;
import java.util.List;
import static dev.endless.world.ForestMap.*;

/** Public, north-up map. Never derived from the block volume or the loot roster. */
public record ForestChart(byte[] terrain,List<Mark> marks) {
    public static final int SIDE=SIZE/4;
    private static final int[] COLORS={
        0x37654b,0x436d50,0x547b50,0x5d8554,0x789755,0x87a55e,
        0x265978,0x387c95,0xb79660,0xebcb85,0xd99150,
        // Canopy, understory and clearing, in Habitat order.
        0xbe7c86,0x728b50,0x93a95b,
        0x92b1a7,0x648e84,0x88ac93,
        0x20483f,0x346150,0x638358,
        0xad5148,0x845641,0x9c754e,
        0x28594a,0x3f7461,0x608c66,
        0x524e6a,0x686677,0x93908c,
        0x4384b9,0x7dc3de,0x345c67,0x7694a2,0xb5cedb,0xd9e8ee,0x859abb,0xf4faff,0x546283,
        0x9faed3,0xc5d8ee,0xc5839f,0xefd0dc,0x94b1bd,0xb5e5ee,
        0x24202a,0x2c6278,0x7e6251,0x63535a,0x94796a,0x78666a,0xe6bc90,0x55a8ac,
        0x242132,0x44394e,0x655566,0x183341,0x2b5260,0x354446,0x574458
    };
    public enum Symbol {
        CAMP(0xff6950,".XXXXX.","XXXXXXX","X.X.X.X","XXXXXXX",".XXXXX.",".X.X.X.","......."),
        TREASURE(0xffcc39,".......",".XXXXX.","XXXXXXX","...X...","XXX.XXX","XXXXXXX","......."),
        TRADER(0x4bf5ce,"..XXX..",".XXXXX.","XX..XXX","XXXXXXX",".XXXXX.","..XXX..","...X..."),
        REST(0xff9634,"...X...","..XX...","..XXX.X",".XXXXXX",".XX.XX.","...X...","XXXXXXX"),
        CABIN(0xffedbf,"...X...","..XXX..",".XXXXX.","XXXXXXX",".XX.XX.",".XX.XX.",".XX.XX."),
        STOREHOUSE(0xffdf9a,".XXXXX.","XXXXXXX",".......","XXXXXXX","X.....X","X.XXX.X","XXXXXXX"),
        RUIN(0xd0c6b7,"X..X..X","XXXXXXX","XXXXXXX",".XXXXX.",".XX.XX.",".XX.XX.","XXX.XXX"),
        SPRING(0x5fd9ff,"...X...","..XXX..","..XXX..",".XXXXX.","XX.XXXX","XXXXXXX",".XXXXX."),
        TRAIL(0xc2ee96,"...X...","...XX..","XXXXXX.","XXXXXXX","XXXXXX.","...XX..","...X..."),
        EVENT(0xeb95ff,"...X...","..XXX..",".XXXXX.","XXX.XXX",".XXXXX.","..XXX..","...X..."),
        START(0x97ff63,"XXXXXXX","XXXXXX.","XXXXX..","XXXXXX.","XXXXXXX","X......","X......"),
        BOSS(0xff4058,"X.....X","XX.X.XX","XXXXXXX","X.X.X.X",".XXXXX.","..XXX..",".X...X.");
        final int color;
        final String[] icon;
        Symbol(int color,String... icon) { this.color=0xff000000|color; this.icon=icon; }
    }
    public record Mark(int pos,Symbol symbol,Feature feature) {
        public int left(int side) { return project(x(pos)+.5,side); }
        public int top(int side) { return project(z(pos)+.5,side); }
    }
    public static int project(double block,int side) { return (int)(block*side/SIZE); }
    public static ForestChart from(ForestMap m) {
        byte[] pixels=new byte[SIDE*SIDE];
        for(int i=0;i<pixels.length;i++) {
            int start=index(i%SIDE*4,i/SIDE*4);
            if(m.mine!=null) {
                int id=44;
                for(int dz=0;dz<4;dz++) for(int dx=0;dx<4;dx++) {
                    int c=m.mine.color(start+dz*SIZE+dx);
                    if(m.mine.levels==null) {
                        if(c<=10 ? id>10 || c>id : id==44) id=c;
                    } else if(minePriority(c)>minePriority(id)) id=c;
                }
                pixels[i]=(byte)id;
                continue;
            }
            int wet=0,open=0,road=0,trees=0;
            boolean bridge=false;
            for(int dz=0;dz<4;dz++) for(int dx=0;dx<4;dx++) {
                int p=start+dz*SIZE+dx;
                if(m.water(p)) wet++;
                if(m.clearing(p)<0) open++;
                if(m.tree(p)>0) trees++;
                road=Math.max(road,m.road(p));
                bridge|=m.bridge(p);
            }
            int ground=m.lush?11+3*m.habitat(start).ordinal()+(trees>0?0:open>=8?2:1):
                    (open>=8?4:trees>0?0:2)+(m.height(start)>=12?1:0);
            int water=wet==16?6:7;
            if(m.cursed) {
                water=wet==16?55:56;
                ground=trees>0?52:open>=8?54:switch(m.habitat(start)) {
                    case MARSH,BIRCH -> 57;
                    case MEADOW,RIDGE -> 58;
                    default -> 53;
                };
            }
            if(m.snowMirror) {
                water=wet==16?29:30;
                ground=m.height(start)>=26?(m.height(start)>=36?36:35):
                        trees>0?31:open>=8?34:m.clearing(start)>10?32:33;
                if(m.winter!=null) ground=switch(m.winter.region[start]) {
                    case RIME -> trees>0?38:39;
                    case BLOSSOM -> trees>0?40:41;
                    case TUNDRA -> trees>0?31:42;
                    case SHORE -> 43;
                    default -> ground;
                };
                if(Math.abs(x(start)-m.entrance().x())<=22 && Math.abs(z(start)-m.entrance().z())<=22) ground=37;
            }
            pixels[i]=(byte)(bridge?10:road!=0?7+road:wet>=6?water:ground);
        }
        var marks=new ArrayList<Mark>();
        for(Point pt:m.interests) marks.add(new Mark(pt.pos(),Symbol.valueOf(pt.kind().name()),pt.feature()));
        marks.add(new Mark(index(m.entrance().x(),m.entrance().z()),Symbol.START,Feature.BASIC));
        marks.add(new Mark(index(m.boss().x(),m.boss().z()),Symbol.BOSS,Feature.BASIC));
        return new ForestChart(pixels,List.copyOf(marks));
    }

    private static int minePriority(int c) {
        return switch(c) {
            case 10,9 -> c;
            case 50 -> 8;
            case 51 -> 7;
            case 8 -> 6;
            case 44 -> 0;
            default -> 1;
        };
    }

    // Rasterize once per GUI size. Preserve thin roads when reducing the terrain.
    public int[] pixels(int side,boolean compact) {
        int[] pixels=new int[side*side];
        for(int z=0;z<side;z++) for(int x=0;x<side;x++) {
            int u=x*SIDE/side,v=z*SIDE/side;
            int id=terrain[v*SIDE+u]&255;
            for(int j=v;j<(z+1)*SIDE/side;j++) for(int i=u;i<(x+1)*SIDE/side;i++) {
                int sample=terrain[j*SIDE+i]&255;
                if(sample>=8 && sample<=10 && (id>10 || sample>id)) id=sample;
            }
            pixels[z*side+x]=0xff000000|COLORS[id<COLORS.length?id:0];
        }
        int scale=compact?1:Math.max(1,side/350);
        for(Mark mark:marks) {
            int cx=mark.left(side),cz=mark.top(side);
            var symbol=mark.symbol;
            for(int pass=0;pass<2;pass++) {
                int r=pass==0?1:0;
                int color=pass==0?0xff17202a:symbol.color;
                for(int y=-3;y<=3;y++) for(int x=-3;x<=3;x++) {
                    if(compact) {
                        boolean visible=switch(symbol) {
                            case BOSS -> Math.abs(x)<=2 && Math.abs(y)<=1 && (y!=-1 || x%2==0);
                            case TRADER,REST -> Math.abs(x)+Math.abs(y)<=2;
                            case TREASURE -> Math.abs(x)<=1 && (y==0 || y==-1);
                            default -> Math.abs(x)+Math.abs(y)<=1;
                        };
                        if(!visible) continue;
                    } else if(symbol.icon[y+3].charAt(x+3)!='X') continue;
                    int dx=cx+x*scale,dz=cz+y*scale;
                    for(int b=Math.max(0,dz-r);b<Math.min(side,dz+scale+r);b++)
                        for(int a=Math.max(0,dx-r);a<Math.min(side,dx+scale+r);a++) pixels[b*side+a]=color;
                }
            }
        }
        return pixels;
    }
}
