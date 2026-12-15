package dev.endless.world;

import static dev.endless.world.ForestMap.*;

/** Local coordinates are rotated so the approach always faces the trail. */
record ForestDetails(Point pt,int floor,byte[] data) {
    private static final int AIR=0, STONE=1, GRASS=3, WATER=4, SOIL=6, WOOD=7, LOG=8, LEAF=9, PINE=12,
            DARK_LOG=14, BUSH=15, MOSS=16, ROCK=18, RED_CAP=19, STEM=20, OAK=22, DARK=23,
            BRICK=24, GLASS=25, LAMP=26, STRAW=27, SHELF=28, BENCH=29, TILE=30, OLD=31,
            LIGHT=32, FIRE=33, BLUE=34, WHITE=35, CHEST=36, RED=37, YELLOW=38, HONEY=39, HIVE=40,
            SLIME=41, COAL=42, IRON=43, EMBER=44, FRUIT=45, BELL=46, ANVIL=47, GLOW=48,
            BROWN=49, LIME=50, BLACK=51, ORANGE=52, PURPLE=53, COPPER=54, MUD=55, GOLD=58;

    static void build(Point point,int y,byte[] blocks) {
        var plot=new ForestDetails(point,y,blocks);
        plot.shape();
        if(point.hasLoot()) {
            plot.put(0,point.feature().lootHeight(),0,CHEST);
            if(point.feature()==Feature.WRECK) plot.put(0,1,-3,CHEST);
        }
    }
    private void put(int x,int y,int z,int id) {
        data[(floor+y)*SIZE*SIZE+pt.at(x,z)]=(byte)id;
    }
    private void box(int x,int y,int z,int x2,int y2,int z2,int id) {
        for(int a=x;a<=x2;a++) for(int b=y;b<=y2;b++) for(int c=z;c<=z2;c++) put(a,b,c,id);
    }
    private void disk(int x,int y,int z,int r,int id) {
        for(int a=-r;a<=r;a++) for(int b=-r;b<=r;b++) if(a*a+b*b<=r*r+1) put(x+a,y,z+b,id);
    }
    private void tree(int x,int z,int h,int r) {
        box(x,1,z,x,h,z,LOG);
        disk(x,h-1,z,r,LEAF);
        disk(x,h,z,r,BUSH);
        disk(x,h+1,z,r-1,LEAF);
    }
    private void cap(int x,int z,int h,int id) {
        box(x,1,z,x,h-1,z,STEM);
        disk(x,h,z,1,id);
    }
    private void roof(int w,int d,int y,int color) {
        for(int a=-w;a<=w;a++) {
            int h=y+(w-Math.abs(a))/2;
            box(a,h,-d,a,h,d,a==0?PINE:color);
        }
    }
    private void stairs(int h,int z) {
        for(int j=1;j<=h;j++) box(j-6,1,z,j-6,j,z+1,WOOD);
        box(Math.min(0,h-6),h,z-1,Math.max(0,h-6),h,z-1,WOOD);
    }
    private void raised(int h,int roofColor) {
        for(int a:new int[]{-3,3}) for(int b:new int[]{-3,3}) box(a,1,b,a,h+3,b,PINE);
        box(-3,h,-3,3,h,3,OAK);
        if(h>0) stairs(h,4);
        roof(4,4,h+4,roofColor);
        box(-2,h+1,-3,2,h+2,-3,WOOD);
        for(int side:new int[]{-3,3}) {
            box(side,h+1,-2,side,h+1,2,WOOD);
            put(side,h+2,2,LAMP);
        }
    }
    private void boat(boolean wet) {
        box(-4,0,-6,4,0,5,wet?WATER:MUD);
        box(-1,0,-5,1,0,3,WOOD);
        for(int side:new int[]{-2,2}) {
            box(side,1,-4,side,1,3,DARK);
            box(side,2,-4,side,2,-2,WOOD);
            put(side,2,3,WOOD);
        }
        box(-1,1,-5,1,2,-5,DARK);
        box(-1,1,4,1,1,4,OAK);
        box(1,1,-1,1,6,-1,PINE);
        box(-1,4,-1,0,6,-1,WHITE);
        put(0,4,-1,AIR);
        if(wet) {
            box(-1,0,5,1,0,6,WOOD);
            box(-1,1,-4,1,1,-2,WATER);
            box(-1,3,-4,1,3,-2,DARK);
        }
    }
    private void shape() {
        switch(pt.feature()) {
            case FRUIT -> {
                for(int a:new int[]{-4,4}) {
                    tree(a,-3,6,2);
                    tree(a,3,5,2);
                    for(int j=-3;j<=3;j+=3) {
                        put(a,1,j+1,FRUIT);
                        put(a/2,1,j,j==0?RED:ORANGE);
                        put(a/2,0,j+1,MUD);
                    }
                }
                box(-1,0,-6,1,0,6,SOIL);
                box(-1,1,-1,1,1,-1,STRAW);
            }
            case BEACH -> {
                boat(false);
                box(-5,0,-5,-4,0,5,WATER);
                for(int i=0;i<3;i++) {
                    box(4,1,i*4-5,4,1,i*4-3,WOOD);
                    put(4,2,i*4-5,YELLOW);
                }
            }
            case HOLLOW -> {
                for(int z=-6;z<=6;z++) {
                    for(int side:new int[]{-2,2}) box(side,1,z,side,3,z,DARK_LOG);
                    if(z<-1 || z>1) box(-1,4,z,1,4,z,LOG);
                    if(z%3==0) put(2,4,z,MOSS);
                }
                box(-1,0,-6,1,0,6,WOOD);
                for(int i=1;i<=4;i++) put(5-i,i,-4,LOG);
            }
            case CAPS -> {
                for(int s:new int[]{-1,1}) for(int j=0;j<3;j++) {
                    int z=j*5-5;
                    cap(6*s,z,2+j,j%2==0?RED_CAP:BROWN);
                    for(int k=1;k<2+j;k++) put((4-j+k)*s,k,z,STEM);
                }
                cap(0,-5,6,RED_CAP);
            }
            case BANYAN -> {
                boat(false);
                for(int s:new int[]{-1,1}) {
                    tree(3*s,-2,10,4);
                    box(Math.min(3*s,4*s),1,-2,Math.max(3*s,4*s),7,-1,DARK_LOG);
                    for(int i=0;i<4;i++) box((4-i)*s,1,i,(4-i)*s,4-i,i,DARK_LOG);
                }
                box(-2,8,-3,2,9,-2,LEAF);
            }
            case WALK -> {
                for(int s:new int[]{-1,1}) {
                    tree(s*4,s*3,10,3);
                    tree(s*4,-s*3,9,3);
                    box(s*3,5,-4,s*3,5,4,WOOD);
                }
                box(-2,5,-4,2,5,4,WOOD);
                stairs(5,5);
                stairs(5,-6);
            }
            case BOUNCE -> {
                for(int j=0;j<3;j++) {
                    int z=5-5*j;
                    box(-3,0,z-1,3,j*2,z+1,MOSS);
                    box(-2,j*2,z-1,2,j*2,z+1,SLIME);
                    for(int x=0;x<j*2;x++) put(4,x+1,z+3-x,STEM);
                }
                cap(-5,0,4,RED_CAP);
                cap(5,-4,6,BROWN);
            }
            case FALLS -> {
                box(-5,1,-5,5,7,3,ROCK);
                box(-4,1,-6,-2,3,5,AIR);
                box(-1,1,2,2,3,3,AIR);
                box(-5,4,3,5,4,5,MOSS);
                box(-2,5,-3,2,7,3,WATER);
                box(-3,4,4,3,4,4,WATER);
                box(-3,1,5,3,4,5,WATER);
                box(-4,0,5,4,0,6,WATER);
                box(-5,8,-4,5,8,-4,MOSS);
                for(int i=1;i<=7;i++) put(6,i,5-i,OLD);
                put(-4,3,0,LIGHT);
            }
            case WIND -> {
                for(int x:new int[]{-5,-2,2,5}) {
                    box(x,1,-4,x,1,4,PINE);
                    box(x-1,1,4,x+1,2,4,MUD);
                    disk(x,1,-5,1,BUSH);
                }
                box(-1,0,-6,1,0,6,SOIL);
            }
            case TUNNEL -> {
                for(int r=0;r<=4;r++) box(-6+r,r,-5+r,6-r,r,5-r,MOSS);
                box(-1,1,-6,1,2,6,AIR);
                box(-1,0,-6,1,0,6,SOIL);
                for(int z:new int[]{-5,5}) { put(-2,1,z,MUD); put(2,1,z,MUD); }
            }
            case NEST -> {
                tree(-2,-1,10,4);
                disk(0,5,0,2,STRAW);
                for(int j=1;j<=5;j++) box(0,1,7-j,0,j,7-j,LOG);
                put(-2,4,0,GOLD); put(1,6,-1,WHITE);
            }
            case WELL,CELLAR -> {
                boolean well=pt.feature()==Feature.WELL;
                int bottom=well?-3:-2;
                box(-2,bottom,-2,2,0,2,well?OLD:WOOD);
                box(-1,bottom+1,-1,1,1,1,AIR);
                if(well) {
                    box(-1,-2,-3,1,0,-2,AIR);
                    for(int x:new int[]{-2,2}) box(x,1,-2,x,1,2,TILE);
                    box(-2,1,-2,2,1,-2,TILE);
                    put(-1,-2,-3,LAMP);
                } else {
                    for(int x:new int[]{-2,2}) {
                        put(x,1,1,MUD); put(x,1,-1,SOIL);
                        put(x,-1,-1,STRAW);
                    }
                    box(-1,1,-2,1,1,0,MUD);
                }
                for(int j=0;j<-bottom;j++) {
                    put(0,bottom+j,j+1,WOOD);
                    box(0,bottom+j+1,j+1,0,2,j+1,AIR);
                }
            }
            case SPLIT -> {
                for(int x:new int[]{-2,1}) box(x,1,-1,x+1,8+x,1,COAL);
                box(-1,0,-2,1,0,1,GLOW);
                put(-1,2,0,GLOW); put(1,3,0,GLOW);
                box(-3,1,-1,-3,2,1,DARK_LOG);
            }
            case WRECK -> boat(true);
            case POST -> {
                raised(5,RED);
                for(int s:new int[]{-1,1}) {
                    tree(s*5,0,12,2);
                    box(s*3,9,0,s*3,12,0,LOG);
                    put(s*2,6,2,RED); put(s*2,7,2,WHITE);
                }
                put(-3,6,0,SHELF);
            }
            case MILL -> {
                raised(0,BRICK);
                box(4,0,-7,6,0,7,WATER);
                for(int y=1;y<=7;y++) for(int z=-3;z<=3;z++) {
                    double r=Math.hypot(y-4,z);
                    if((r>=2.6 && r<3.6) || z==0 || y==4) put(5,y,z,DARK);
                }
                box(3,4,0,5,4,0,LOG);
                box(-2,1,-2,-1,2,-2,STRAW);
            }
            case APIARY -> {
                raised(0,STRAW);
                for(int s:new int[]{-5,5}) for(int z=-4;z<=4;z+=4) {
                    put(s,1,z,OAK); put(s,2,z,HIVE); put(s,3,z,DARK);
                    put(s,0,z+1,HONEY);
                }
            }
            case RESIN -> {
                raised(0,DARK);
                for(int s:new int[]{-5,5}) {
                    tree(s,-2,8,2);
                    put(s,2,-1,HONEY);
                    box(s,1,-1,s,1,2,OAK);
                    put(s,1,3,COAL);
                }
                put(-2,1,-1,BENCH);
            }
            case KILNS -> {
                for(int a=-1;a<=1;a++) {
                    int x=a*4,z=a==0?-4:1;
                    disk(x,1,z,2,MUD);disk(x,2,z,2,BRICK);disk(x,3,z,1,MUD);
                    put(x,1,z+2,AIR);put(x,1,z+1,a==1?EMBER:COAL);
                    put(x,4,z,a==1?FIRE:COAL);
                }
            }
            case FISH -> {
                box(-6,0,-6,6,0,4,WATER);
                raised(3,BLUE);
                box(-3,3,4,-1,3,5,WOOD);
                box(-2,4,3,-2,5,3,AIR);
                for(int x=-2;x<=2;x+=2) put(x,5,-2,WHITE);
                box(4,1,-4,5,1,3,WOOD);
                box(-2,1,-1,2,1,-1,OAK);
            }
            case LOOKOUT -> {
                raised(9,DARK);
                box(3,10,3,3,11,3,AIR);
                put(2,9,3,WOOD);
                for(int h=3;h<=6;h+=3) box(-3,h,-3,3,h,-3,LOG);
                box(-6,0,-4,-4,0,1,WATER);
                box(2,13,0,2,16,0,PINE);
                box(3,15,0,5,16,0,RED);
            }
            case GLASSHOUSE -> {
                for(int x=-5;x<=5;x++) for(int z=-4;z<=4;z++) {
                    int h=5-Math.abs(x)/3;
                    if(x<1 || z<0) put(x,h,z,z%4==0?COPPER:GLASS);
                    if((Math.abs(x)==5 || Math.abs(z)==4) && !(z==4 && Math.abs(x)<=1))
                        box(x,1,z,x,h-1,z,Math.abs(x)==5 && z%4==0?COPPER:GLASS);
                    if(Math.abs(x)==3 && Math.abs(z)<4) {
                        put(x,1,z,MUD); put(x,2,z,z%2==0?LEAF:LIME);
                    }
                }
            }
            case RAIN -> {
                disk(0,0,0,5,MOSS);
                for(int s:new int[]{-4,4}) {
                    cap(s,2,3,BROWN); cap(s,-3,4,RED_CAP);
                }
                put(0,1,0,GLOW);
            }
            case SMITH -> {
                put(-2,1,-4,ANVIL);put(2,1,-4,BENCH);
                put(-2,1,-5,IRON);
            }
            case TREEHOUSE -> {
                tree(0,0,14,6);
                raised(7,OAK);
                box(0,8,0,0,10,0,AIR);
                for(int s:new int[]{-1,1}) for(int j=1;j<=6;j++)
                    box((6-j)*s,1,0,(6-j)*s,j,0,LOG);
                box(-2,8,-2,2,8,-2,SHELF);
            }
            case FLOWER -> {
                disk(0,0,0,5,BUSH);
                for(int s:new int[]{-1,1}) {
                    box(2*s,1,-2,2*s,2,2,PURPLE);
                    put(2*s,3,-1,WHITE);put(2*s,3,1,WHITE);
                }
                box(-2,1,-2,2,4,-2,RED);
                box(-1,1,-1,1,1,0,LIME);
                put(0,1,0,HONEY);
            }
            case BELL -> {
                for(int s:new int[]{-3,3}) {
                    for(int z:new int[]{-3,3}) box(s,1,z,s,10,z,OLD);
                    tree(s+Integer.signum(s),-1,11,3);
                    box(s,6,-3,s,6,3,LOG);
                }
                box(-3,6,3,3,6,3,LOG);
                box(-3,7,-3,3,7,3,TILE);
                stairs(7,4);
                roof(4,4,11,COPPER);
                put(0,8,0,BELL);
            }
            default -> throw new IllegalStateException(pt.feature().name());
        }
    }
}
