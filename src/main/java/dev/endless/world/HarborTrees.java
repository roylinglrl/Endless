package dev.endless.world;

import java.util.ArrayList;
import java.util.List;

/** Small, reusable voxel stamps. Coordinates are offsets from the ground under the trunk. */
final class HarborTrees {
    static final int RADIUS=5;
    record Cell(int x,int y,int z,String block,boolean wood) {}
    static final List<Cell> FIR=fir(18,4), SPRUCE=fir(13,3), YOUNG=fir(9,2);
    static final List<Cell> PINE=pine();
    static final List<Cell> APPLE=orchard("oak_log","oak_leaves","flowering_azalea_leaves");
    static final List<Cell> CHERRY=orchard("cherry_log","cherry_leaves","cherry_leaves");
    static final List<Cell> BIRCH=birch();

    private final List<Cell> cells=new ArrayList<>();
    private final String trunk;
    private HarborTrees(String trunk) { this.trunk=trunk; }
    private void stem(int x,int z,int low,int high) {
        for(int y=low;y<=high;y++) cells.add(new Cell(x,y,z,trunk,true));
    }

    private void layer(int x,int y,int z,int r,String leaf) {
        String block=leaf+"[persistent=true]";
        for(int a=-r;a<=r;a++) for(int b=-r;b<=r;b++) {
            int rr=a*a+b*b;
            if(rr>r*r+(r>1?1:0)) continue;
            if(rr>=r*r && r>1 && Math.floorMod(37*a+17*b+y*3,7)<2) continue;
            cells.add(new Cell(x+a,y,z+b,block,false));
        }
    }

    private void crown(int x,int y,int z,int r,String leaf) {
        layer(x,y-1,z,r-1,leaf);
        layer(x,y,z,r,leaf);
        layer(x,y+1,z,r,leaf);
        layer(x,y+2,z,r-1,leaf);
    }

    private static List<Cell> fir(int height,int radius) {
        var t=new HarborTrees("spruce_log");
        t.stem(0,0,1,height-1);
        for(int y=height;y>=4;y-=3) {
            int r=Math.min(radius,1+(height-y)/3);
            t.layer(0,y+1,0,r-1,"spruce_leaves");
            t.layer(0,y,0,r,"spruce_leaves");
            t.layer(0,y-1,0,Math.max(1,r-1),"spruce_leaves");
            if(r>=2) {
                int side=y%2==0?1:-1;
                t.layer(side*(r-1),y-1,1,1,"spruce_leaves");
                t.layer(-side,y-1,1-r,1,"spruce_leaves");
            }
        }
        if(height>10) {
            t.layer(0,3,0,radius-1,"spruce_leaves");
            t.layer(0,4,0,radius,"spruce_leaves");
        }
        return List.copyOf(t.cells);
    }

    private static List<Cell> pine() {
        var t=new HarborTrees("spruce_log");
        t.stem(0,0,1,4);
        t.stem(1,0,4,7);
        t.stem(2,0,7,9);
        t.stem(1,1,5,6);
        t.stem(0,1,6,6);
        t.layer(-1,6,1,2,"spruce_leaves");
        t.layer(-1,7,1,1,"spruce_leaves");
        t.layer(2,8,-1,3,"spruce_leaves");
        t.layer(3,9,0,2,"spruce_leaves");
        t.layer(3,10,0,1,"spruce_leaves");
        return List.copyOf(t.cells);
    }

    private static List<Cell> orchard(String trunk,String leaf,String accent) {
        var t=new HarborTrees(trunk);
        t.stem(0,0,1,7);
        t.stem(-1,0,4,5);
        t.stem(-2,0,5,6);
        t.stem(1,0,5,6);
        t.stem(1,1,6,7);
        t.crown(-2,6,0,2,accent);
        t.crown(2,7,1,2,leaf);
        t.crown(0,8,-1,3,leaf);
        t.layer(2,6,-1,2,accent);
        return List.copyOf(t.cells);
    }

    private static List<Cell> birch() {
        var t=new HarborTrees("birch_log");
        t.stem(0,0,1,10);
        t.stem(-1,0,6,7);
        t.crown(-1,7,0,2,"birch_leaves");
        t.crown(1,9,0,2,"birch_leaves");
        t.layer(0,11,0,1,"birch_leaves");
        t.layer(0,12,0,0,"birch_leaves");
        return List.copyOf(t.cells);
    }
}
