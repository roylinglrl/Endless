package dev.endless.world;

import java.util.*;
import static dev.endless.world.ForestMap.*;

/** Rail haulage through central pits, with walkable mining galleries on both sides. Coordinates are local to the expedition. */
final class MinePlan {
    static final int TRACK=24, HEIGHT=94, MAIN=320, ENTRY=586, FIRST=510, END=66;
    static final int VERSION=3, NS=1, EW=2, NE=3, NW=4, SE=5, SW=6;
    final boolean open;
    final MineLevels levels;
    record Hall(int x,int z,int rx,int rz,boolean great,boolean pit) {}
    final List<Hall> halls=new ArrayList<>();
    final List<Site> sites=new ArrayList<>();
    final List<Link> links=new ArrayList<>();
    final List<Point> points=new ArrayList<>();
    final List<Camp> camps=new ArrayList<>();
    final List<Integer> secrets=new ArrayList<>();
    final byte[] floor=new byte[SIZE*SIZE],roof=new byte[SIZE*SIZE],lane=new byte[SIZE*SIZE],
            axis=new byte[SIZE*SIZE],room=new byte[SIZE*SIZE];
    final BitSet bridge=new BitSet(SIZE*SIZE);
    final ForestMap map;
    final int crest;
    private int nextId;

    MinePlan(ForestMap map,int version) {
        this.map=map;
        var rng=new SplittableRandom(map.seed^0xc40258feL);
        open=version>=2;
        if(open) {
            crest=openMine(rng);
            terraces();
        } else crest=legacy(rng);
        levels=version>=3?new MineLevels(this):null;
    }

    // Existing runs stream additional tiles after a reload. Keep their original seed sequence.
    private int legacy(SplittableRandom rng) {
        int[] xs={rng.nextInt(58,89),rng.nextInt(180,211),MAIN,rng.nextInt(431,460),rng.nextInt(553,584)};
        int[] zs={FIRST,rng.nextInt(388,411),rng.nextInt(277,299),rng.nextInt(165,188),END};
        sites.add(new Site(MAIN,ENTRY,3,Habitat.RIDGE));
        int[][] nodes=new int[5][5];
        var offers=new ArrayList<Kind>();
        for(int i=0;i<20;i++) offers.add(i<11?Kind.CAMP:i<15?Kind.TREASURE:i<18?Kind.STOREHOUSE:Kind.SPRING);
        Collections.shuffle(offers,new Random(rng.nextLong()));
        for(int row=0;row<5;row++) for(int col=0;col<5;col++) {
            if(row==4 && col==2) continue;
            int x=xs[col],z=zs[row];
            boolean central=col==2,grand=central && row%2==0;
            int rx=grand?71:central?30:rng.nextInt(19,40),rz=grand?48:central?24:rng.nextInt(16,32);
            nodes[row][col]=hall(x,z,rx,rz,grand,grand);
            if(central) {
                if(row==0) points.add(new Point(Kind.TRAIL,index(x+16,z+9),SIZE));
                if(row==1) station(Kind.TRADER,x+9,z+8,rng);
                if(row==2) station(Kind.REST,x-10,z+8,rng);
                if(row==3) station(Kind.CAMP,x-9,z-8,rng);
            } else station(offers.removeLast(),x+(rng.nextBoolean()?7:-7),z+(rng.nextBoolean()?7:-7),rng);
            if(grand) hiddenDrift(x,z);
        }
        nodes[4][2]=hall(MAIN,END,59,43,true,false);
        int last=0;
        for(int row=0;row<5;row++) {
            line(last,nodes[row][2],true);
            last=nodes[row][2];
            // The boss has only the main approach. Outer galleries reconnect further south.
            if(row<4) for(int col=0;col<4;col++) line(nodes[row][col],nodes[row][col+1],false);
            for(int col:new int[]{0,1,3,4}) if(row>0 && (row==4 || rng.nextDouble()<.54))
                line(nodes[row-1][col],nodes[row][col],false);
        }
        int crest=crest(zs[1]);
        for(int row=1;row<=3;row++) {
            // A small freight cache in an alcove beside the through line.
            int z=(zs[row]+zs[row+1])/2;
            int side=rng.nextBoolean()?1:-1;
            int center=MAIN+side*6;
            carve(center,z,5,5,6);
            points.add(new Point(Kind.CABIN,index(center,z),-side));
        }
        return crest;
    }

    private int crest(int next) {
        // The first long sightline needs a crest so the player cannot see the void beyond loaded tiles.
        int crest=(FIRST-48+next+24)/2;
        for(int d=-9;d<=9;d++) for(int x=MAIN-3;x<=MAIN+3;x++) {
            int p=index(x,crest+d);
            int grade=Math.min(3,(11-Math.abs(d))/3);
            floor[p]=(byte)(TRACK+grade);
            roof[p]=(byte)Math.max(roof[p],floor[p]+6);
        }
        return crest;
    }

    private void hiddenDrift(int x,int z) {
        // A blind upper drift extends into the back wall. Keep it off the public rail map.
        for(int depth=19;depth<=56;depth++) for(int offset=-2;offset<=2;offset++) {
            int q=index(x-19+offset,z-depth);
            if(roof[q]==0) floor[q]=TRACK+10;
            roof[q]=(byte)Math.max(roof[q],TRACK+16);
        }
        secrets.add(index(x-19,z-55));
    }

    // Sample the two flanks independently. Farthest-candidate placement avoids a visible grid.
    private int openMine(SplittableRandom rng) {
        sites.add(new Site(MAIN,ENTRY,3,Habitat.RIDGE));
        int mid=MAIN+(rng.nextBoolean()?1:-1)*rng.nextInt(34,48);
        int[] zs={FIRST,rng.nextInt(394,408),rng.nextInt(282,295),rng.nextInt(162,179),END};
        int[] hubs=new int[4];
        for(int r=0;r<4;r++) {
            int x=r==2?mid:MAIN,z=zs[r];
            boolean pit=r%2==0;
            hubs[r]=hall(x,z,pit?77:40,pit?50:32,pit,pit);
            if(pit) hiddenDrift(x,z);
            switch(r) {
                case 0 -> points.add(new Point(Kind.TRAIL,index(x+16,z+9),SIZE));
                case 1 -> station(Kind.TRADER,x+9,z+8,rng);
                case 2 -> station(Kind.REST,x-10,z+8,rng);
                case 3 -> station(Kind.CAMP,x-9,z-8,rng);
            }
        }
        var offers=new ArrayList<Kind>();
        for(int i=0;i<20;i++) offers.add(i<11?Kind.CAMP:i<15?Kind.TREASURE:i<18?Kind.STOREHOUSE:Kind.SPRING);
        Collections.shuffle(offers,new Random(rng.nextLong()));
        int bypass=0;
        for(int side:new int[]{-1,1}) {
            var wing=new ArrayList<Integer>();
            for(int n=0;n<10;n++) {
                int x=0,z=0;
                double best=-1;
                for(int j=0;j<80;j++) {
                    int u=MAIN+side*rng.nextInt(116,254),v=rng.nextInt(70,565);
                    double gap=SIZE;
                    for(Site s:sites) gap=Math.min(gap,Math.hypot(u-s.x(),v-s.z()));
                    double score=gap*rng.nextDouble(.83,1);
                    if(score>best) { best=score; x=u; z=v; }
                }
                wing.add(hall(x,z,rng.nextInt(29,48),rng.nextInt(25,43),false,false));
                station(offers.removeLast(),x+(rng.nextBoolean()?7:-7),z+(rng.nextBoolean()?7:-7),rng);
            }
            connectWing(wing,hubs,rng);
            int nearest=Collections.min(wing,Comparator.comparingDouble(i->sites.getFirst().distance(sites.get(i))));
            if(bypass==0 || sites.getFirst().distance(sites.get(nearest))<sites.getFirst().distance(sites.get(bypass))) bypass=nearest;
        }
        drift(0,bypass,rng);
        int boss=hall(MAIN,END,59,43,true,false);
        line(0,hubs[0],true);
        line(hubs[0],hubs[1],true);
        transfer(hubs[1],hubs[2],zs[2]+62);
        transfer(hubs[2],hubs[3],zs[2]-69);
        line(hubs[3],boss,true);
        int crest=crest(zs[1]);
        for(int z:new int[]{zs[1]-21,zs[2]-39,(zs[3]+END)/2}) {
            int side=z==zs[2]-39?1:rng.nextBoolean()?1:-1;
            int center=(z==zs[2]-39?mid:MAIN)+side*7;
            carve(center,z,4,4,7);
            points.add(new Point(Kind.CABIN,index(center,z),-side));
        }
        return crest;
    }

    private void connectWing(List<Integer> wing,int[] hubs,SplittableRandom rng) {
        // Give every junction an alternative to the rails. Then grow a connected
        // tree through the side sites and close short loops at its dead ends.
        for(int hub:hubs) {
            Site start=sites.get(hub);
            int target=Collections.min(wing,Comparator.comparingDouble(i->start.distance(sites.get(i))));
            drift(hub,target,rng);
        }
        var reached=new ArrayList<Integer>();
        reached.add(wing.getFirst());
        while(reached.size()<wing.size()) {
            double best=Double.MAX_VALUE;
            int from=-1,to=-1;
            for(int a:reached) for(int b:wing) if(!reached.contains(b)) {
                double d=sites.get(a).distance(sites.get(b));
                if(d<best) { best=d; from=a; to=b; }
            }
            drift(from,to,rng);
            reached.add(to);
        }
        for(int a:wing) {
            var adjacent=new HashSet<Integer>();
            for(Link e:links) {
                if(e.from()==a) adjacent.add(e.to());
                if(e.to()==a) adjacent.add(e.from());
            }
            if(adjacent.size()>=3 || adjacent.size()==2 && rng.nextDouble()>.38) continue;
            wing.stream().filter(b->b!=a && !adjacent.contains(b))
                    .min(Comparator.comparingDouble(b->sites.get(a).distance(sites.get(b))))
                    .ifPresent(b->drift(a,b,rng));
        }
    }

    private void drift(int a,int b,SplittableRandom rng) {
        Site s=sites.get(a),t=sites.get(b);
        int dx=t.x()-s.x(),dz=t.z()-s.z();
        double length=s.distance(t);
        boolean junction=a>0 && a<=4;
        int steps=(int)Math.ceil(length*(a<=4?5:2));
        int[] path=new int[steps+1];
        int size=0;
        double bend=rng.nextDouble(-.22,.22)*length;
        double pocket=rng.nextDouble(.33,.67);
        int swell=rng.nextInt(6,17);
        boolean vault=!junction && (a+b)%3==0;
        for(int k=0;k<=steps;k++) {
            double f=k/(double)steps;
            double bow=Math.sin(Math.PI*f)*bend;
            double u=s.x()+f*dx-bow*dz/length,v=s.z()+f*dz+bow*dx/length;
            // Keep the openings clear of the lift, chasm and gallery stairs.
            if(a==0) {
                // The first few metres share the rails, then skirt the lip of the entrance pit.
                double split=Math.clamp((f-.045)/.955,0,1);
                u=s.x()+split*dx;
                double lead=Math.min(f*length,12);
                double turn=Math.clamp((Math.abs(u-s.x())-38)/(Math.abs(dx)-38),0,1);
                v=s.z()-lead+(t.z()-s.z()+lead)*turn*turn*(3-2*turn);
            } else if(junction) {
                u=s.x()+f*dx;
                double turn=Math.clamp((f*Math.abs(dx)-32)/(Math.abs(dx)-32),0,1);
                v=s.z()+(v-s.z())*turn*turn*(3-2*turn);
            }
            int x=(int)Math.round(u),z=(int)Math.round(v);
            int p=index(x,z);
            if(size>0 && path[size-1]==p) continue;
            path[size++]=p;
            double open=Math.exp(-Math.pow((f-pocket)*(vault?3:6),2));
            double width=5.5+open*(vault?swell+15:swell)+map.noise(x,z,15,238)*2;
            if(a==0) width=Math.min(width,2.5+f*46);
            int r=(int)Math.ceil(width+2);
            for(int j=-r;j<=r;j++) for(int i=-r;i<=r;i++) {
                double d=Math.sqrt(i*i+j*j);
                if(d>width+2) continue;
                if(x+i<5 || z+j<5 || x+i>=SIZE-5 || z+j>=SIZE-5) continue;
                int q=index(x+i,z+j);
                if(room[q]!=0 && floor[q]<TRACK) continue;
                double edge=width-d;
                if(edge<2 && edge+map.noise(x+i,z+j,6,376)*2<0) continue;
                int h=6+(int)(Math.min(1,Math.max(0,edge)/width)*(4+open*(vault?31:16)));
                if(roof[q]==0 || d<=3) floor[q]=TRACK;
                if(d<=2.3 && vault && room[q]==0) h+=3;
                roof[q]=(byte)Math.max(roof[q],TRACK+h);
                if(d<=2.3) lane[q]=1;
            }
        }
        links.add(new Link(a,b,false,Arrays.copyOf(path,size)));
    }

    // A timber trestle turns the line across a transverse fault. Both approaches
    // stay level, with a continuous pair of real rail curves at the abutments.
    private void transfer(int a,int b,int z) {
        Site s=sites.get(a),t=sites.get(b);
        int lo=Math.min(s.x(),t.x()),hi=Math.max(s.x(),t.x());
        for(int x=lo-17;x<=hi+17;x++) for(int v=z-15;v<=z+15;v++) {
            double d=Math.hypot((2.*x-lo-hi)/(hi-lo+30),(v-z)/13.)+.13*map.noise(x,v,8,156);
            if(d>1) continue;
            int p=index(x,v);
            if(roof[p]==0) floor[p]=TRACK;
            roof[p]=(byte)Math.max(roof[p],TRACK+10+22*(1-d));
            if(x>lo+4 && x<hi-4 && d<.82)
                floor[p]=(byte)(TRACK-Math.max(1,(int)(18*(.85-d))));
        }
        int[] path=new int[s.z()-t.z()+hi-lo+1];
        int k=0;
        for(int v=s.z();v>z;v--) path[k++]=index(s.x(),v);
        for(int x=s.x();x!=t.x();x+=Integer.signum(t.x()-s.x())) path[k++]=index(x,z);
        for(int v=z;v>=t.z();v--) path[k++]=index(t.x(),v);
        for(int i=0;i<path.length;i++) {
            int p=path[i];
            boolean across=z(p)==z;
            int shape=across?EW:NS;
            if(across && x(p)==s.x()) shape=s.x()==lo?SE:SW;
            if(across && x(p)==t.x()) shape=t.x()==lo?NE:NW;
            axis[p]=(byte)shape;
            for(int off=-3;off<=3;off++) {
                int q=p+off*(across?SIZE:1);
                if(floor[q]!=0 && floor[q]<TRACK) {
                    if(Math.abs(off)>2) continue;
                    bridge.set(q);
                } else floor[q]=TRACK;
                lane[q]=2;
                roof[q]=(byte)Math.max(roof[q],TRACK+6);
            }
        }
        links.add(new Link(a,b,true,path));
    }

    private void terraces() {
        // A single height field lets crossing footpaths agree on their shared floor.
        for(int p=0;p<roof.length;p++) if(roof[p]!=0 && floor[p]>=TRACK) {
            int x=x(p),z=z(p);
            double outer=Math.clamp((Math.abs(x-MAIN)-91)/49.,0,1);
            if(outer==0) continue;
            double rise=outer*(7+6*map.noise(x,z,61,357)+2*map.noise(x,z,29,358));
            int lift=(int)Math.round(Math.max(0,rise));
            floor[p]+=lift;
            roof[p]=(byte)Math.min(HEIGHT-2,roof[p]+lift);
        }
        for(Point pt:points) {
            int p=pt.pos();
            if(Math.abs(x(p)-MAIN)<=90) continue;
            for(int a=-6;a<=6;a++) for(int b=-6;b<=6;b++) {
                int q=p+a+b*SIZE;
                floor[q]=floor[p];
                roof[q]=(byte)Math.max(roof[q],floor[p]+8);
            }
        }
    }

    private void station(Kind kind,int x,int z,SplittableRandom rng) {
        int p=index(x,z);
        carve(x,z,4,4,7);
        points.add(new Point(kind,p,z%2==0?SIZE:-SIZE));
        if(kind!=Kind.CAMP) return;
        int[] offsets={-4,-4*SIZE,4*SIZE,4,3*SIZE+3,-3*SIZE-3,3*SIZE-3};
        var guards=new ArrayList<Guard>();
        int n=rng.nextInt(4,8);
        for(int i=0;i<n;i++) guards.add(new Guard(nextId++,p+offsets[i],
                i==0?Species.VINDICATOR:rng.nextBoolean()?Species.HUSK:Species.CRICKET));
        camps.add(new Camp(p,List.copyOf(guards),List.of(p)));
    }
    private int hall(int x,int z,int rx,int rz,boolean great,boolean pit) {
        halls.add(new Hall(x,z,rx,rz,great,pit));
        sites.add(new Site(x,z,rx,Habitat.RIDGE));
        for(int dz=-rz-7;dz<=rz+7;dz++) for(int dx=-rx-7;dx<=rx+7;dx++) {
            int u=x+dx,v=z+dz,p=index(u,v);
            double noise=map.fbm(u,v,14,305);
            double d=Math.hypot(dx/(double)rx,dz/(double)rz)+noise*.118;
            if(open && !great) {
                d+=.22*map.noise(u,v,25,404)+.12*noise;
                if(Math.abs(dx)<=15 && Math.abs(dz)<=15) d=Math.min(.55,d);
            }
            if(d>=1) continue;
            if(open && (room[p]!=0 || lane[p]!=0)) continue;
            room[p]=(byte)halls.size();
            double arch=Math.sqrt(1-d*d);
            int height=(int)((great?49:rx*(open?.76:.48))*arch+6+map.fbm(u,v,12,311)*(great?12:5));
            roof[p]=(byte)(TRACK+Math.clamp(height,6,65));
            int rise=(int)Math.round(Math.max(0,d-.59)*12+noise*2);
            floor[p]=(byte)(TRACK+(d>.59?Math.max(0,rise):0));
            if(open && !great && Math.abs(dx)<=15 && Math.abs(dz)<=15) floor[p]=TRACK;
            if(open) roof[p]=(byte)Math.max(roof[p],floor[p]+5);
            if(great && Math.abs(dx)<=32 && Math.abs(dz)<=15) floor[p]=TRACK;
            if(great && Math.abs(dx)<=36 && Math.abs(dz+20)<=4) floor[p]=TRACK;
            if(pit && acrossPit(dx,dz,noise)) {
                int cut=Math.min(dz-15,43-dz);
                floor[p]=(byte)Math.max(5,TRACK-3-Math.min(17,cut*3)+(int)(noise*3));
                // Two cut stone ramps return to track level at the northern lip.
                if(Math.abs(Math.abs(dx)-11)<=2)
                    floor[p]=(byte)(TRACK-Math.min(18,dz-15));
            }
        }
        return sites.size()-1;
    }
    private boolean acrossPit(int dx,int dz,double n) {
        return dz>=16 && dz<=42 && Math.abs(dx+6)<34+n*5 && dz+Math.abs(dx)*.21<=43;
    }
    private void carve(int cx,int cz,int rx,int rz,int h) {
        for(int z=cz-rz;z<=cz+rz;z++) for(int x=cx-rx;x<=cx+rx;x++) {
            int p=index(x,z);
            floor[p]=TRACK;
            roof[p]=(byte)Math.max(roof[p],TRACK+h);
        }
    }
    private void line(int a,int b,boolean main) {
        Site from=sites.get(a),to=sites.get(b);
        int dx=Integer.signum(to.x()-from.x()),dz=Integer.signum(to.z()-from.z());
        if((dx==0)==(dz==0)) throw new IllegalArgumentException("Diagonal crosscut");
        int length=Math.abs(to.x()-from.x())+Math.abs(to.z()-from.z());
        int[] path=new int[length+1];
        int width=main?3:2;
        for(int k=0;k<=length;k++) {
            int center=index(from.x()+k*dx,from.z()+k*dz);
            path[k]=center;
            axis[center]|=(byte)(dx==0?NS:EW);
            for(int off=-width;off<=width;off++) {
                int p=center+off*(dx==0?1:SIZE);
                if(floor[p]!=0 && floor[p]<TRACK && main) {
                    if(Math.abs(off)>2) continue;
                    bridge.set(p);
                } else floor[p]=TRACK;
                lane[p]=(byte)Math.max(lane[p],main?2:1);
                roof[p]=(byte)Math.max(roof[p],TRACK+(main?6:5));
            }
        }
        links.add(new Link(a,b,main,path));
    }
    int walk(int p) {
        if(roof[p]!=0 && secrets.contains(p)) return TRACK+10;
        return bridge.get(p)?TRACK:floor[p];
    }
    Hall hall(int p) { return room[p]==0?null:halls.get(room[p]-1); }
    int color(int p) {
        if(bridge.get(p)) return 10;
        if(levels!=null && levels.center.get(p) && lane[p]!=2) return 50;
        if(lane[p]!=0) return 7+lane[p];
        if(levels!=null && levels.lower.get(p)) return 51;
        if(roof[p]==0) return 44;
        if(floor[p]<TRACK) return 45;
        return room[p]==0?46:floor[p]>TRACK?47:roof[p]>TRACK+27?48:49;
    }
}
