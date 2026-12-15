package dev.endless.world;

import java.util.Arrays;
import java.util.List;

/** Dimensions are inclusive; heights are relative to the plaza. Open sea is supplied by harbor.json. */
final class HarborTerrain {
    static final int BASE=88, WATER=76-BASE, LOW=WATER-7, HIGH=108;
    private static final int QUAY=WATER+2;
    // Includes the entire underwater shelf and the ends of the piers.
    static final int OPEN_SEA=144;
    // Three smoothing passes plus a slope stencil and the widest tree canopy.
    private static final int MARGIN=7, BORDER=MARGIN+HarborTrees.RADIUS;
    private final int x0,z0,x1,z1,width;
    record Plot(int x1,int z1,int x2,int z2,int floor) {
        double distance(int x,int z) {
            return Math.hypot(Math.max(0,Math.max(x1-x,x-x2)),Math.max(0,Math.max(z1-z,z-z2)));
        }
    }
    static final List<Plot> PLOTS=List.of(
            new Plot(-22,-63,16,-32,7),  // upper green
            new Plot(-53,-9,-24,11,2),
            new Plot(34,-69,67,-42,5),
            new Plot(17,10,43,29,0),
            new Plot(-40,19,-15,33,0),
            new Plot(-111,45,-88,65,9),  // headland
            new Plot(-96,-18,-72,3,8),
            new Plot(-78,-73,-49,-46,13),
            new Plot(75,49,101,70,3),
            new Plot(64,-10,89,11,3),
            new Plot(90,-56,113,-33,8),
            new Plot(-37,-110,-9,-86,14),
            new Plot(18,-22,39,0,1),
            new Plot(9,-101,41,-80,10),  // ridge lane
            new Plot(-120,-63,-96,-37,12),
            new Plot(-81,17,-61,35,6),
            new Plot(73,21,97,38,4),
            new Plot(61,-97,85,-77,9));

    private final String[][] columns;
    private final double[] distance,grade,breadth,plots,shore;
    private final int[] floor;
    private final boolean[] street;

    HarborTerrain(int x,int z,int size) {
        x0=x-BORDER; z0=z-BORDER;
        width=size+2*BORDER;
        x1=x0+width-1; z1=z0+width-1;
        int area=width*width;
        columns=new String[area][];
        distance=new double[area];
        grade=new double[area];
        breadth=new double[area];
        plots=new double[area];
        shore=new double[area];
        floor=new int[area];
        street=new boolean[area];
        Arrays.fill(distance,1000);
        if (x1>=-112 && x0<=111 && z1>=-102 && z0<=76) lanes();
        for(int u=x0;u<=x1;u++) {
            double coast=coastline(u);
            for(int v=z0;v<=z1;v++) shape(u,v,coast-v);
        }
        soften();
        for(int v=z0+MARGIN;v<=z1-MARGIN;v++)
            for(int u=x0+MARGIN;u<=x1-MARGIN;u++) surface(u,v);
        if (x1>=-92 && x0<=91 && z1>=-80 && z0<=98) waterfront();
        groves();
    }

    private int idx(int x,int z) { return (z-z0)*width+x-x0; }
    String[] column(int x,int z) { return columns[idx(x,z)]; }
    private boolean contains(int x,int z) { return x>=x0 && x<=x1 && z>=z0 && z<=z1; }
    private void put(int x,int y,int z,String key) {
        if (!contains(x,z)) return;
        int i=idx(x,z);
        if (columns[i]==null) columns[i]=new String[HIGH-LOW+1];
        columns[i][y-LOW]=key;
    }

    private static int hash(int x,int z) {
        int h=x*0x63d83595 ^ z*0x27d4eb2d;
        h=(h^(h>>>16))*0x45d9f3b;
        return (h^(h>>>16))&Integer.MAX_VALUE;
    }
    private static double mix(double a,double b,double t) { return a+(b-a)*t; }
    private static double smooth(double n) {
        double t=Math.clamp(n,0,1);
        return t*t*(3-2*t);
    }
    private static double noise(double x,double z,double period) {
        x/=period; z/=period;
        int i=(int)Math.floor(x),j=(int)Math.floor(z);
        double u=smooth(x-i),v=smooth(z-j);
        return mix(mix(hash(i,j),hash(i+1,j),u),mix(hash(i,j+1),hash(i+1,j+1),u),v)/1073741824.-1;
    }
    private static double hill(double x,double z,double cx,double cz,double w,double d) {
        double a=(x-cx)/w,b=(z-cz)/d;
        return Math.exp(-a*a-b*b);
    }


    // A point on each path has a height as well as a position. Keep the tangent continuous
    // around turns so all the small branch roads join the slopes at walking grade.
    private void path(double width,int... points) {
        for(int i=0;i<points.length-3;i+=3) {
            int a=Math.max(0,i-3),d=Math.min(i+6,points.length-3);
            if (Math.max(points[i],points[i+3])+16<x0 || Math.min(points[i],points[i+3])-16>x1 ||
                    Math.max(points[i+1],points[i+4])+16<z0 || Math.min(points[i+1],points[i+4])-16>z1) continue;
            int steps=(int)Math.ceil(Math.hypot(points[i]-points[i+3],points[i+1]-points[i+4])*2);
            double[] p=new double[3];
            for(int j=0;j<=steps;j++) {
                double t=j/(double)steps;
                for(int k=0;k<3;k++) {
                    double b=points[i+k],c=points[i+3+k];
                    p[k]=mix(b,c,smooth(t))+.5*t*(1-t)*((1-t)*(c-points[a+k])-t*(points[d+k]-b));
                }
                for(int z=Math.max(z0,(int)p[1]-9);z<=Math.min(z1,(int)p[1]+9);z++)
                    for(int x=Math.max(x0,(int)p[0]-9);x<=Math.min(x1,(int)p[0]+9);x++) {
                        int n=idx(x,z);
                        double r=Math.hypot(x-p[0],z-p[1]);
                        if(r>=distance[n]) continue;
                        distance[n]=r;
                        grade[n]=p[2];
                        breadth[n]=width;
                    }
            }
        }
    }

    private void lanes() {
        // Market street and the two cliff walks. The central descent leaves a clear view to sea.
        path(2.8, 0,6,0, 0,18,0, 0,26,-1, 0,39,-8, 0,46,-10);
        path(2.1, -87,53,9, -79,47,7, -67,42,5, -55,34,3, -47,21,1,
                -40,15,0, -21,15,0, -12,16,0, 0,18,0, 9,26,0, 15,34,0,
                34,34,0, 46,31,0, 57,36,1, 66,47,3, 68,59,3, 74,62,3);
        // Quayside approaches wind down both sides of the cut.
        path(1.9, -55,34,3, -51,40,1, -44,43,-2, -34,42,-6, -25,45,-10, -25,49,-10);
        path(1.9, -12,16,0, -9,24,0, -9,34,-3, -16,40,-7, -19,46,-10);
        path(1.9, 46,31,0, 42,38,-2, 34,41,-6, 25,46,-10, 25,49,-10);
        path(1.6, 15,34,0, 11,37,-3, 10,43,-8, 10,47,-10);

        // High street, western switchback and the upper ridge.
        path(2.5, 0,-6,0, 0,-14,0, 3,-20,3, 1,-26,6, -3,-31,7);
        path(2.1, -9,0,0, -18,-2,1, -26,-15,2, -39,-23,5, -41,-37,9,
                -37,-55,10, -40,-71,12, -31,-79,14, -23,-85,14);
        path(1.9, -41,-37,9, -28,-28,7, -15,-26,6, 1,-26,6, 20,-29,4,
                36,-35,4, 55,-34,5, 68,-28,5, 80,-30,7, 89,-39,8);
        path(1.9, -31,-79,14, -14,-75,11, 2,-71,9, 23,-67,7, 25,-49,5, 20,-29,4);
        path(1.7, 41,-36,4, 43,-41,5);
        path(1.6, 2,-71,9, 1,-87,11, 8,-92,10);
        path(1.9, 23,-67,7, 34,-74,7, 51,-75,8, 54,-84,9, 60,-87,9);
        path(1.7, 51,-75,8, 70,-71,8, 78,-63,9, 80,-49,9, 80,-30,7);

        // Along the western bluff, the lower return road links back to the plaza.
        path(1.9, -79,47,7, -86,37,7, -89,24,7, -83,10,7, -68,4,7,
                -64,-17,8, -72,-32,10, -68,-40,13, -50,-39,11, -41,-37,9);
        path(1.6, -68,4,7, -71,-3,8);
        path(1.7, -64,-17,8, -54,-20,7, -39,-23,5);
        path(1.7, -68,4,7, -58,13,4, -47,21,1);
        path(1.6, -37,-55,10, -48,-55,13);
        path(1.7, -72,-32,10, -88,-31,10, -97,-36,12);
        path(1.6, -88,-31,10, -86,-55,13, -81,-77,14, -58,-82,15, -40,-71,12);
        path(1.6, -18,-2,1, -18,7,1, -12,16,0);

        // Orchard lanes on the eastern slope.
        path(2.2, 7,0,0, 16,5,0, 35,5,0, 50,1,2, 54,-13,3, 68,-28,5);
        path(1.7, 28,-1,1, 28,5,0, 28,9,0);
        path(1.8, 50,1,2, 52,18,1, 46,31,0);
        path(1.6, 50,1,2, 63,3,3);
        path(1.9, 57,36,1, 63,25,3, 74,16,4, 93,10,4, 97,-7,5, 91,-21,7, 97,-32,8);
        path(1.7, 91,-21,7, 80,-30,7);
        path(1.6, 66,47,3, 79,44,3, 91,44,4, 95,39,4);
        path(1.7, 20,-29,4, 11,-20,2, 10,-9,1, 16,5,0);
        path(1.7, 16,5,0, 11,12,0, 9,26,0);
    }

    // One continuous shoreline: z increases towards the sea. There is no
    // second crossing inland, even far beyond the town and the original map.
    private static double coastline(int x) {
        double along=smooth((Math.abs(x)-18)/65.);
        double outer=smooth((Math.abs(x)-109)/68.);
        double harbor=49+37*along+6*hill(x,0,-56,0,16,1);
        double strand=77+11*noise(x,37,106)+5*noise(x,-77,32);
        double headlands=smooth((Math.abs(x)-41)/31.);
        return mix(harbor,strand,outer)+2.2*noise(x,12,10)+.9*noise(x,29,4)
                +13*hill(x,0,92,0,29,1)
                +headlands*(8*noise(x+61,24,24)+3*noise(x,-7,6));
    }

    // Broad saddles keep the hillside open behind the green. Narrow spurs carry
    // the ridge down to the two ends of the beach, clear of the building lots.
    private static double highlands(int x,int z,double inland) {
        double wild=smooth(Math.max((Math.abs(x)-101)/48.,(-z-91)/48.))*smooth(inland/26.);
        if(wild==0) return 0;
        double u=x+11*noise(x+121,z,33),v=z+9*noise(x,z-72,26);
        double peaks=54*hill(u,v,-67,-157,46,29)+42*hill(u,v,52,-150,37,33)
                +40*hill(u,v,-157,-45,33,81)+24*hill(u,v,150,-69,42,75)
                +23*hill(u,v,-146,43,38,36)+21*hill(u,v,115,-177,49,43);
        double folds=1-Math.abs(noise(u+541,v,23));
        double detail=10*(folds*folds-.55)+4*noise(u,v,10)+2*noise(x,v,5);
        return wild*(peaks+detail*(.42+Math.min(1,peaks/32.)));
    }

    private void shape(int x,int z,double inland) {
        int i=idx(x,z);
        if (z>56 && Math.abs(x)<=35) inland=Math.min(inland,-6-(z-57)*.65);
        shore[i]=inland;
        if (inland < -14) {
            floor[i]=LOW-1;
            return;
        }
        double ridge=15*hill(x,z,-80,-87,64,36)+13*hill(x,z,20,-114,69,35)
                +11*hill(x,z,111,-63,42,45)+8*hill(x,z,-110,6,44,59)
                +10*hill(x,z,-104,66,42,34)+4*hill(x,z,110,53,34,41);
        double radius=Math.hypot(x,z);
        double uplands=smooth((radius-107)/75.)*smooth(inland/72.);
        double land=1+ridge+Math.clamp(-z,0,120)*.04
                +uplands*(9+8*noise(x+95,z,65)+5*noise(x,z-81,31))
                +noise(x+31,z,19)*3.5+noise(x,z+92,9)*1.8+noise(x,z,4)*.8
                +highlands(x,z,inland);
        // Narrow shelves under the headland and a longer strip of sand to the east.
        double east=smooth((x-41)/32.);
        double shelf=1+east*7+2*noise(x+5,z,12);
        double beach=mix(6,13,east)+noise(x,7,17)*2.3;
        double terrain=inland<=0 ? Math.max(LOW-1,WATER-.65+inland*(.56-.18*east)) :
                mix(WATER-.5,Math.max(0,land),smooth((inland-shelf)/beach));
        if (inland>0) {
            // Low spurs of broken dark rock at the foot of the western headland.
            double spur=Math.max(0,noise(x-72,z,5)+.3*noise(x,z,2));
            if(x< -48 && inland<7) terrain=Math.max(terrain,WATER+spur*5);
            terrain=Math.max(WATER+.55,terrain);
        }
        terrain=mix(0,terrain,smooth((radius-12.5)/9.));
        double road=distance[i],w=breadth[i];
        terrain=mix(terrain,grade[i],1-smooth((road-w-.4)/7.5));
        // Cut a level apron into the foot of the bank, keeping the quay free of high ground.
        if (z<=56 && Math.abs(x)<=42) {
            double edge=Math.hypot(Math.max(0,Math.abs(x)-34),Math.max(0,46-z));
            terrain=mix(terrain,QUAY,1-smooth(edge/7.));
        }
        street[i]=road<w+.23*noise(x,z,3) || radius<7.3+.55*noise(x+30,z,5) ||
                Math.abs(x)+Math.abs(z)<15 && Math.min(Math.abs(x),Math.abs(z))<=2;
        double nearest=1000;
        int pad=0;
        if (radius<155) for(var plot:PLOTS) {
            double d=plot.distance(x,z);
            if(d<nearest) { nearest=d; pad=plot.floor; }
        }
        plots[i]=nearest;
        double feather=1-smooth(nearest/(11+2*noise(x+4,z,8)));
        terrain=mix(terrain,pad,feather*smooth((road-w+.6)/3.));
        if (nearest==0) { terrain=pad; street[i]=false; }
        floor[i]=Math.clamp(Math.round(terrain),LOW-1,HIGH-22);
    }

    private void soften() {
        for(int pass=0;pass<3;pass++) {
            int[] old=floor.clone();
            for(int z=z0+2;z<=z1-2;z++) for(int x=x0+2;x<=x1-2;x++) {
                int i=idx(x,z);
                if (plots[i]==0 || Math.abs(x)<=34 && z>=46 && z<=56 || street[i] || old[i]<=WATER || Math.hypot(x,z)<13) continue;
                int sum=0;
                for(int u=-2;u<=2;u++) for(int v=-2;v<=2;v++) sum+=old[idx(x+u,z+v)];
                double strength=plots[i]<9 || distance[i]<8 ? .78 : shore[i]<14 || old[i]>20 ? .22 : .5;
                floor[i]=Math.max(WATER+1,(int)Math.round(mix(old[i],sum/25.,strength)));
            }
        }
    }
    private static final String[] RISERS={"spruce_stairs[facing=south]","spruce_stairs[facing=north]",
            "spruce_stairs[facing=east]","spruce_stairs[facing=west]"};

    private String pathTile(int i,int x,int z,int roll) {
        if ((long)x*x+(long)z*z<62) return roll<25?"andesite":roll<72?"stone_bricks":roll<94?"cobblestone":"tuff_bricks";
        for(int k=0;k<RISERS.length;k++) {
            int next=i+switch(k) {case 0 -> -width; case 1 -> width; case 2 -> -1; default -> 1;};
            if (street[next] && floor[next]==floor[i]-1 && grade[next]<grade[i]-.15
                    && Math.abs(grade[next]-floor[next])<.55) return RISERS[k];
        }
        double edge=distance[i]/breadth[i];
        if (edge<.7) return roll<88?"dirt_path":"packed_mud";
        return roll<54?"dirt_path":roll<86?"coarse_dirt":"packed_mud";
    }

    // Mineral seams follow the cliff face across neighbouring columns.
    private static String rock(int y,int seam,boolean coast) {
        int layer=Math.floorMod(y+seam,17);
        if (!coast && y+seam*2>48) {
            if(y+2*seam>58 && layer>3) return "calcite";
            if(layer>=4 && layer<=12) return "diorite";
        }
        if (coast && y<=WATER+1) return layer<8?"smooth_basalt":"tuff";
        if (layer<=2) return "tuff";
        if (layer==3 || layer==11) return "andesite";
        if (layer==12 && coast) return "diorite";
        if (layer>=13 && layer<=15) return coast?"andesite":"tuff";
        return "stone";
    }

    private void surface(int x,int z) {
        int i=idx(x,z),y=floor[i];
        if (y<LOW) return;
        int roll=hash(x,z)%100;
        int slope=0;
        for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++)
            slope=Math.max(slope,y-floor[idx(x+dx,z+dz)]);
        boolean coast=shore[i]<16;
        boolean beach=y<=WATER+1 || y<=WATER+2 && shore[i]<10+noise(x,z,7)*3;
        double patch=noise(x+17,z,7)+.34*noise(x,z-23,3);
        boolean bluff=coast && x< -45 && shore[i]<8+patch*3;
        boolean crag=slope>=3 || bluff || slope>=2 && (y>16 || patch>.12)
                || y>36+patch*7 && (slope>0 || patch<.2);
        int seam=(int)Math.floor(noise(x+315,z,19)*3+noise(x,z,6)*1.4);
        String tile;
        if (plots[i]==0) tile="grass_block";
        else if (street[i]) tile=pathTile(i,x,z,roll);
        else if (crag) tile=rock(y,seam,coast);
        else if (beach) tile=patch<-.4 || x<0 && patch<.16?"gravel":"sand";
        else if (plots[i]>1 && distance[i]>breadth[i]+1 && Math.hypot(x,z)>14 && patch<-.41)
            tile=y>13 && patch<-.68?"podzol":"moss_block";
        else tile="grass_block";

        // Fill only the exposed skin with strata. The solid interior uses a single state.
        String[] col=columns[i]=new String[HIGH-LOW+1];
        int skin=Math.max(LOW,y-Math.max(3,slope));
        Arrays.fill(col,0,skin-LOW,"stone");
        for(int h=skin;h<y;h++)
            col[h-LOW]=crag || h<y-3?rock(h,seam,coast):beach?"sandstone":"dirt";
        col[y-LOW]=tile;
        if (street[i] || Math.abs(x)<=35 && z>=45 || plots[i]<1 || Math.hypot(x,z)<7) return;
        if (y<WATER-1 && patch>.07 && roll<37) put(x,y+1,z,"seagrass");
        if (y<=WATER) return;
        if (beach) {
            if (!crag && roll<14 && patch>.11) put(x,y+1,z,"short_dry_grass");
            return;
        }
        if (crag) {
            if(y<32 && patch>.01 && roll<44) put(x,y+1,z,"moss_carpet");
            return;
        }
        // Drift planting follows the slope: blue and white on the water side,
        // rose and lilac in the eastern orchards and fern beds under the firs.
        double drift=noise(x-97,z+8,6)+.31*noise(x,z,2);
        String plant=null;
        if (y>32) {
            if (roll<16) plant="fern";
        } else if (drift>.20 && roll<68) {
            if (x>21 && z> -68) plant=roll<12?"white_tulip":patch>0?"pink_tulip":"allium";
            else plant=roll<13?"azure_bluet":patch>.09?"cornflower":"oxeye_daisy";
        } else if (roll<42) plant=patch<-.2 || y>15?"fern":"short_grass";
        if (plant!=null) put(x,y+1,z,plant);
    }

    private void lamp(int x,int z) {
        if (!contains(x,z)) return;
        int i=idx(x,z);
        if (plots[i]==0 || floor[i]<=WATER) return;
        int y=floor[i];
        put(x,y+1,z,"cobblestone");
        put(x,y+2,z,"spruce_fence");
        put(x,y+3,z,"lantern");
    }

    private void waterfront() {
        // Stone quay with projecting ribs and a timber edge.
        for(int x=Math.max(-34,x0);x<=Math.min(34,x1);x++) for(int z=Math.max(46,z0);z<=Math.min(56,z1);z++) {
            boolean edge=z==56 || Math.abs(x)==34;
            if(edge) for(int y=LOW;y<QUAY;y++) {
                int roll=hash(x+3*y,z)%100;
                put(x,y,z,roll<18?"mossy_stone_bricks":roll<37?"andesite":"stone_bricks");
            }
            int roll=hash(x,z)%100;
            put(x,QUAY,z,edge?"dark_oak_wood":z==46 || z==54 || x%11==0?"stone_bricks":
                    roll<14?"cobblestone":roll<47?"andesite":roll<80?"stone":"tuff_bricks");
        }
        // The main berth has a widened loading head. The other two leave the approach open.
        deck(-33,56,-28,77);
        deck(-12,56,-4,88);
        deck(-20,87,0,94);
        deck(20,56,26,83);
        deck(16,82,29,86);
        for(int x:new int[]{-34,-23,-17,3,11,17,34}) bollard(x,56,false);
        for(int x:new int[]{-31,-15,6,29}) harborLight(x,48);
        for(int[] pair:new int[][]{{-33,-28,77},{-12,-4,86},{20,26,81}}) {
            for(int z=56;z<=pair[2];z+=7) {
                bollard(pair[0],z,false);
                bollard(pair[1],z,false);
            }
            harborLight(pair[0],63);
        }
        for(int x:new int[]{-20,0}) {
            bollard(x,87,false);
            harborLight(x,94);
        }
        for(int x:new int[]{16,29}) {
            bollard(x,82,false);
            harborLight(x,86);
        }
        // A low step along each sheltered berth for boarding from water.
        for(int z=69;z<=74;z++) {
            put(-3,QUAY-1,z,"spruce_stairs[facing=west]");
            put(-2,WATER,z,"spruce_stairs[facing=west,waterlogged=true]");
            put(19,QUAY-1,z,"spruce_stairs[facing=east]");
            put(18,WATER,z,"spruce_stairs[facing=east,waterlogged=true]");
        }
        for(int[] p:new int[][]{{-7,7},{7,8},{8,-6},{-8,-8},{-22,-6},{-32,-18},{6,-23},
                {-49,23},{-59,-15},{18,-33},{47,6},{55,17},{62,34},{-4,-68},
                {-65,40},{-5,27},{5,40},{-75,44},{73,-22},{-42,-48},{-30,38},
                {-14,40},{37,37},{69,42},{-86,16},{-45,-70},{56,-69},{79,-43}}) lamp(p[0],p[1]);
    }

    private void deck(int left,int start,int right,int end) {
        for(int x=Math.max(left,x0);x<=Math.min(right,x1);x++)
            for(int z=Math.max(start,z0);z<=Math.min(end,z1);z++) {
                boolean rim=x==left || x==right || z==end;
                put(x,QUAY,z,rim?"dark_oak_wood":"spruce_planks");
                if(rim || (z-start)%7==0) put(x,QUAY-1,z,"spruce_wood");
            }
    }

    private void bollard(int x,int z,boolean tall) {
        if(!contains(x,z)) return;
        for(int y=LOW;y<=QUAY+1;y++) put(x,y,z,"stripped_spruce_log");
        if (tall) for(int y=QUAY+2;y<=QUAY+4;y++) put(x,y,z,"spruce_fence");
    }

    private void harborLight(int x,int z) {
        bollard(x,z,true);
        int dx=x<0?1:-1;
        for(int a=0;a<=2;a++) put(x+dx*a,QUAY+5,z,"dark_oak_wood");
        put(x+dx*2,QUAY+4,z,"iron_chain");
        put(x+dx*2,QUAY+3,z,"lantern[hanging=true]");
    }

    private void groves() {
        for(int z=z0+MARGIN;z<=z1-MARGIN;z++) for(int x=x0+MARGIN;x<=x1-MARGIN;x++) {
            int i=idx(x,z),y=floor[i];
            if(y<=WATER+2 || y>43 || plots[i]<1.5 || distance[i]<breadth[i]+1.4 ||
                    Math.hypot(x,z)<14 || Math.abs(x)<=37 && z>=42 ||
                    Math.abs(x)<7 && z>=12 || Math.abs(x)<6 && z>=-30 && z<0) continue;
            String ground=columns[i][y-LOW];
            if(!"grass_block".equals(ground) && !"moss_block".equals(ground) && !"podzol".equals(ground)) continue;
            double wild=smooth((Math.hypot(x,z)-80)/60.);
            double grove=noise(x+83,z+1,14);
            int seed=hash(z+841,x+4);
            boolean orchard=x>18 && z> -73 && x<145 && y<15;
            if(plots[i]>3 && distance[i]>breadth[i]+2.4 && seed%1000<32+wild*18+grove*37
                    && spaced(x,z,seed%1000)) {
                boolean wind=shore[i]<23 && x<0 && seed%3!=0;
                List<HarborTrees.Cell> stamp;
                if(wind) stamp=HarborTrees.PINE;
                else if(y>12 || z< -86 || x< -110 || x<0 && shore[i]<23) {
                    stamp=switch((seed/47)%5) {
                        case 0 -> HarborTrees.YOUNG;
                        case 1 -> HarborTrees.FIR;
                        default -> HarborTrees.SPRUCE;
                    };
                } else if(orchard && grove>-.2 && seed%5<3) stamp=HarborTrees.CHERRY;
                else stamp=seed%3==0?HarborTrees.BIRCH:HarborTrees.APPLE;
                plantTree(x,y,z,stamp,wind?(seed%5==1?3:0):(seed/1024)&3);
            } else if (grove>.05 && hash(x-47,z+55)%100<14) {
                put(x,y+1,z,grove>.42?"flowering_azalea_leaves[persistent=true]":"azalea_leaves[persistent=true]");
            } else if (grove<-.5 && hash(z-55,x)%100<17) {
                put(x,y+1,z,seed%3==0?"andesite":"mossy_cobblestone");
            }
        }
    }

    // Local minima give the same spacing on both sides of a chunk boundary.
    private static boolean spaced(int x,int z,int priority) {
        for(int a=-3;a<=3;a++) for(int b=-3;b<=3;b++)
            if(a*a+b*b<=12 && hash(z+b+841,x+a+4)%1000<priority) return false;
        return true;
    }

    private void plantTree(int x,int y,int z,List<HarborTrees.Cell> stamp,int turn) {
        for(var cell:stamp) {
            int a=cell.x(),b=cell.z();
            int u=x+switch(turn){case 1->-b; case 2->-a; case 3->b; default->a;};
            int v=z+switch(turn){case 1->a; case 2->-b; case 3->-a; default->b;};
            int h=y+cell.y();
            if(u<x0+BORDER || u>x1-BORDER || v<z0+BORDER || v>z1-BORDER) continue;
            int i=idx(u,v);
            if(plots[i]==0 || h<=floor[i] || street[i] && h<=floor[i]+4 ||
                    Math.abs(u)<=35 && v>=45 || Math.abs(u)<=4 && v>10) continue;
            String existing=columns[i]==null?null:columns[i][h-LOW];
            if(existing==null || cell.wood() && (cell.y()==1 || existing.contains("leaves")))
                put(u,h,v,cell.block());
        }
    }
}
