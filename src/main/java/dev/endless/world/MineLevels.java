package dev.endless.world;

import java.util.*;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.MinePlan.*;
import static dev.endless.world.ForestBlocks.hash;

/** Additional walkable surfaces. Keep the lower terrain and the existing rail elevations independent. */
final class MineLevels {
    final byte[] upper=new byte[SIZE*SIZE];
    final BitSet wood=new BitSet(), lower=new BitSet(), edge=new BitSet(), center=new BitSet();
    final List<int[]> walks=new ArrayList<>();
    private final MinePlan plan;
    private final Map<Integer,Double> distance=new HashMap<>();

    MineLevels(MinePlan plan) {
        this.plan=plan;
        for(Hall h:plan.halls) if(h.pit()) {
            for(int sign:new int[]{-1,1}) for(int a=33;a<=36;a++) for(int b=-20;b<=-13;b++)
                plan.floor[index(h.x()+sign*a,h.z()+b)]=TRACK;
            sump(h);
            balconies(h);
        }
        for(Hall h:plan.halls) if(!h.great() && Math.abs(h.x()-MAIN)>100) sideCut(h);
        for(int p:distance.keySet()) {
            if(plan.floor[p]>upper[p]) plan.floor[p]=upper[p];
            if(upper[p-1]==0 || upper[p+1]==0 || upper[p-SIZE]==0 || upper[p+SIZE]==0) edge.set(p);
        }
        distance.clear();
    }

    // A flooded excavation below the viaduct. Two cut stairs descend to a dry
    // causeway between the piers. The flanks rise again along natural shelves.
    private void sump(Hall h) {
        for(int a=-35;a<=35;a++) for(int b=15;b<=34;b++) {
            int x=h.x()+a,z=h.z()+b,p=index(x,z),d=Math.abs(a);
            if(plan.roof[p]==0) continue;
            double rough=plan.map.noise(x,z,5,610);
            int level;
            if(d<=13 && b>=31) {
                level=TRACK-16;
            } else if(d>=9 && d<=13 && b<=30) {
                level=TRACK-Math.max(0,b-15);
            } else if(d>=14 && d<=33 && Math.abs(b-(32-Math.max(0,d-16)))<=3+rough*1.6) {
                level=TRACK-16+Math.clamp(d-15,0,16);
            } else continue;
            plan.floor[p]=(byte)level;
            if(d<=2) plan.bridge.set(p);
            lower.set(p);
        }
    }

    private void balconies(Hall h) {
        boolean ring=h.z()!=FIRST;
        for(int sign:new int[]{-1,1}) {
            int bow=hash(plan.map.seed,h.x()+sign,h.z())%6;
            // Join the freight gallery from the side, leaving its track and stairs intact.
            int[][] points={
                {sign*23,-19,10}, {sign*26,-14,10},{sign*37,-10,12},
                {sign*(49+bow),-14,15},{sign*(56+bow),-6,16},
                {sign*(54+bow),7,16},{sign*50,18,ring?17:13},
                {sign*42,26,ring?18:9},{sign*(ring?34:37),ring?31:21,ring?18:5},
                {sign*(ring?31:34),ring?34:11,ring?18:0}
            };
            trace(h,TRACK,points,true);
        }
        if(ring) trace(h,TRACK,new int[][]{
                {-31,34,18},{-22,35,18},{-10,35,16},{0,35,16},
                {12,35,16},{24,34,18},{31,34,18}},true);
    }

    // Only install an upper bypass where both feet can meet the ground without
    // crossing a station or blocking a low tunnel. Alternate banks between halls.
    private void sideCut(Hall h) {
        int sign=(hash(plan.map.seed,h.x(),h.z())&1)==0?1:-1;
        int base=plan.floor[index(h.x(),h.z())];
        for(int attempt=0;attempt<2;attempt++,sign=-sign) {
            int reach=Math.min(32,h.rx()-5);
            int[][] route={{sign*10,-13,0},{sign*19,-13,5},{sign*reach,-8,10},
                    {sign*(reach+2),2,11},{sign*reach,10,10},{sign*19,14,5},{sign*10,13,0}};
            // The two landings may both be below the centre of a terraced hall.
            // Grade each incline from the actual bank to avoid a two-block step.
            for(int end:new int[]{0,route.length-1}) {
                int[] landing=route[end];
                landing[2]=plan.floor[index(h.x()+landing[0],h.z()+landing[1])]-base;
            }
            if(trace(h,base,route,false)) return;
        }
    }

    private record Sample(int x,int z,int y,boolean planks) {}
    private boolean trace(Hall h,int base,int[][] knots,boolean pit) {
        var samples=new ArrayList<Sample>();
        for(int j=1;j<knots.length;j++) {
            int[] a=knots[j-1],b=knots[j];
            int steps=Math.max(Math.abs(a[0]-b[0]),Math.abs(a[1]-b[1]));
            for(int k=j==1?0:1;k<=steps;k++) {
                double f=k/(double)steps;
                int x=h.x()+a[0]+(int)Math.round((b[0]-a[0])*f);
                int z=h.z()+a[1]+(int)Math.round((b[1]-a[1])*f);
                int y=base+a[2]+(int)Math.round((b[2]-a[2])*f);
                int p=index(x,z);
                if(!pit) {
                    if(upper[p]!=0 || plan.roof[p]==0 || plan.room[p]==0 || plan.hall(p)!=h) return false;
                    if(plan.lane[p]!=0 && y-plan.walk(p)<6) return false;
                    if(y<=base+5) {
                        if(plan.lane[p]!=0 || Math.abs(plan.floor[p]-base)>2) return false;
                        y=Math.max(y,plan.floor[p]);
                    }
                }
                boolean deck=pit ? Math.abs(x-h.x())<=39 || Math.abs(z-h.z())<6 :
                        Math.abs(z-h.z())<7 || y<=base+4;
                samples.add(new Sample(x,z,y,deck));
            }
        }
        if(!pit) {
            for(Point pt:plan.points) {
                int q=pt.pos();
                if(Math.abs(x(q)-h.x())>44 || Math.abs(z(q)-h.z())>30) continue;
                for(var s:samples) if(Math.abs(x(q)-s.x)<=8 && Math.abs(z(q)-s.z)<=8) return false;
            }
        }
        int[] path=new int[samples.size()];
        int k=0;
        for(var s:samples) {
            path[k++]=index(s.x,s.z);
            center.set(index(s.x,s.z));
            for(int u=-4;u<=4;u++) for(int v=-4;v<=4;v++) {
                int x=s.x+u,z=s.z+v,p=index(x,z);
                double d=Math.hypot(u,v);
                if(d>(s.planks?2.35:3.6+plan.map.noise(x,z,5,689)) || d>=distance.getOrDefault(p,10.)) continue;
                if(pit && z<=h.z()-19 && Math.abs(x-h.x())>24) continue;
                if((plan.lane[p]!=0 || lower.get(p)) && s.y-plan.walk(p)<6) continue;
                if(plan.roof[p]==0) {
                    plan.floor[p]=(byte)base;
                    plan.room[p]=(byte)(plan.halls.indexOf(h)+1);
                }
                plan.roof[p]=(byte)Math.max(plan.roof[p],s.y+7);
                distance.put(p,d);
                upper[p]=(byte)s.y;
                wood.set(p,s.planks);
            }
        }
        walks.add(path);
        return true;
    }
}
