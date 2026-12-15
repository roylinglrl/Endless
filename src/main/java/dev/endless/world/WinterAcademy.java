package dev.endless.world;

import java.util.*;
import static dev.endless.world.ForestLibrary.*;

/** One authored, north-facing campus, compiled once into the same sparse columns as a schematic. */
final class WinterAcademy {
    private static final int WOOD=7, LOG=12, BOOKS=28, STONE=30, LIGHT=80, GOLD=58, WHITE=77;
    private final int slate,glass,roof,fence,desk,cyan,carved,timber;
    private final int[][] columns=new int[47*47][];
    private WinterAcademy(int first) {
        slate=first+4; glass=first+5; roof=first+8; fence=first+9;
        desk=first+10; cyan=first+11; carved=first+12; timber=first+13;
    }
    private void put(int x,int y,int z,int block) {
        int i=(z+23)*47+x+23;
        if(columns[i]==null) columns[i]=new int[36];
        columns[i][y]=block;
    }
    static Piece build(int first) {
        var campus=new WinterAcademy(first);
        campus.gate();
        for(int side:new int[]{-1,1}) {
            campus.spire(side*12,-14,side);
            campus.hall(side);
            for(int z:new int[]{-5,4,14,21}) {
                int x=side*5;
                campus.put(x,1,z,30);
                campus.put(x,2,z,campus.fence);
                campus.put(x,3,z,campus.fence);
                campus.put(x,4,z,LIGHT);
                campus.put(x,5,z,campus.slate);
            }
        }
        var result=new ArrayList<Column>();
        for(int i=0;i<campus.columns.length;i++) {
            int[] c=campus.columns[i];
            if(c==null) continue;
            int end=c.length;
            while(end>0 && c[end-1]==0) end--;
            if(end>0) result.add(new Column(i%47-23,i/47-23,0,Arrays.copyOf(c,end)));
        }
        return new Piece(1,36,List.copyOf(result));
    }

    private void gate() {
        // Broad vaulted passage with a luminous eight-pointed seal on both faces.
        for(int x=-9;x<=9;x++) for(int z=-18;z<=-10;z++) {
            int a=Math.abs(x),b=Math.abs(z+14);
            int opening=a<=1?8:a==2?7:a==3?6:0;
            for(int y=opening+1;y<=14;y++) {
                if(b<4 && a<9 && y!=9 && y!=14 && a!=4) continue;
                int wall=y<=2?STONE:y==9 || y==14 || a==4 || a==8?LOG:
                        a>=5 && a<=7 && y>=4 && y<=7?glass:WHITE;
                put(x,y,z,wall);
            }
            if(opening>0) put(x,opening+1,z,b==4?carved:WOOD);
            if(a==0 && b==0) put(x,9,z,LIGHT);
            if(b==4 && a<=6) {
                for(int h=0;h<=6-a;h++) put(x,15+h,z,WHITE);
                for(int y=9;y<=19;y++) {
                    int dy=Math.abs(y-14),r=a+dy;
                    if(r<=5) put(x,y,z+(z<-14?-1:1),r==5?slate:r==4?GOLD:
                            a==0 || dy==0 || a==dy?LIGHT:roof);
                }
            }
        }
        for(int x=-9;x<=9;x++) for(int z=-20;z<=-8;z++) {
            int y=22-Math.abs(x);
            put(x,y,z,slate);
            if(x!=0) put(x,y-1,z,Math.abs(z+14)==6?timber:roof);
        }
        put(0,23,-14,GOLD);
        put(0,24,-14,32);
        for(int s:new int[]{-1,1}) for(int y=1;y<=14;y++) {
            put(4*s,y,-9,y==1 || y==9?carved:LOG);
            put(7*s,y,-9,y==1 || y==9?carved:LOG);
            if(y>=3 && y<=7) put(6*s,y,-9,y==4?GOLD:cyan);
        }
    }

    private void spire(int cx,int cz,int side) {
        for(int dx=-5;dx<=5;dx++) for(int dz=-5;dz<=5;dz++) {
            int a=Math.abs(dx),b=Math.abs(dz),r=Math.max(a,b),d=Math.min(a,b);
            int x=cx+dx,z=cz+dz;
            if(r<=4 && a+b<=7) {
                put(x,0,z,STONE);
                for(int y=1;y<=19;y++) {
                    if(y==8 || y==15 || y==19) { put(x,y,z,y==19?slate:WOOD); continue; }
                    if(r<4) continue;
                    if(d<=1 && dz==4 && y<5) continue;
                    int block=y<=2?STONE:d==3?LOG:y==9 || y==14?timber:WHITE;
                    if(d<2 && (y>=4 && y<=6 || y>=10 && y<=13 || y>=16)) block=d==0?LIGHT:glass;
                    put(x,y,z,block);
                }
                if(r==3 && b<3) for(int y=1;y<=4;y++) put(x,y,z,BOOKS);
            }
            if(r==5 && d<4) for(int y:new int[]{8,15,19}) put(x,y,z,slate);
            int shell=Math.max(r,(a+b+1)*2/3);
            if(shell<=5) {
                int y=20+(5-shell)*2;
                put(x,y,z,slate);
                put(x,y-1,z,d==0?LOG:roof);
            }
        }
        put(cx,31,cz,GOLD);
        for(int h=32;h<=35;h++) put(cx,h,cz,fence);
        for(int i=1;i<=4;i++) for(int h=0;h<3;h++)
            if(i<4 || h!=1) put(cx+side*i,35-h-i/3,cz,h==1 && i==2?GOLD:cyan);
    }

    private void hall(int side) {
        // Two accessible reading rooms flank the central walk. The open doors face the courtyard.
        for(int u=-7;u<=7;u++) for(int v=-9;v<=9;v++) {
            int x=side*(15+u),z=12+v,a=Math.abs(u),b=Math.abs(v);
            if(a<=6 && b<=8) {
                put(x,0,z,WOOD);
                for(int y=1;y<=8;y++) {
                    if(y==8) { put(x,y,z,v%4==0?LOG:WOOD); continue; }
                    if(a!=6 && b!=8) continue;
                    if(u==-6 && b<=1 && y<=4) continue;
                    int block=y==1?STONE:v%4==0 && a==6 || b==8 && u%3==0 || y==6?LOG:
                            y>=3 && y<=5?glass:WHITE;
                    put(x,y,z,block);
                }
                if(b==8) for(int h=1;h<=6-a;h++) put(x,8+h,z,a==0?LOG:a+h==6?timber:WHITE);
                if((u==5 || b==7 && a<=4) && v%4!=0)
                    for(int y=1;y<=3;y++) put(x,y,z,BOOKS);
                if(u==0 && v%4==0) { put(x,7,z,fence); put(x,6,z,LIGHT); }
                if(a<=2 && (b==3 || b==5)) put(x,1,z,b==3?desk:WOOD);
                if(u==-5 && b==2) put(x,2,z,LIGHT);
            }
            put(x,15-a,z,slate);
            put(x,14-a,z,b==9?timber:roof);
        }
    }
}
