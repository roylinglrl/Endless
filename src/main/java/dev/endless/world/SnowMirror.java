package dev.endless.world;

import java.util.*;
import static dev.endless.world.ForestMap.*;
import static dev.endless.world.ForestLibrary.*;
import static dev.endless.world.ForestBlocks.hash;
import static dev.endless.world.WinterBiomes.Material.*;

/** Cold terrain uses the same saved roads, guarded sites and template pools as the forest. */
final class SnowMirror {
    private static final List<String> MATERIALS=List.of("snow_block","packed_ice","blue_ice","snow",
            "deepslate_tiles","light_blue_stained_glass","polished_andesite","smooth_stone","dark_prismarine",
            "spruce_fence","spruce_slab","cyan_wool","chiseled_stone_bricks","stripped_spruce_log");
    private final ForestMap map;
    private final int snow,ice,blue,dusting,slate,andesite,paving;
    private final byte[] peaks=new byte[SIZE*SIZE];

    // Append to a private copy so a new scene never shifts block IDs in an existing save.
    static ForestLibrary library(ForestLibrary base) {
        var extra=new ArrayList<>(base.extra);
        int first=ForestBlocks.count()+extra.size();
        for(String id:MATERIALS) extra.add("minecraft:"+id);
        var pools=new LinkedHashMap<>(base.pools);
        pools.put("academy",new Pool(1,1,false,false,List.of(WinterAcademy.build(first))));
        WinterBiomes.compile(extra,pools,first);
        return new ForestLibrary(extra,pools);
    }

    SnowMirror(ForestMap map) {
        this.map=map;
        int first=ForestBlocks.count()+map.library.nativeExtra-MATERIALS.size()-(map.winter==null?0:WinterBiomes.COUNT);
        snow=first; ice=first+1; blue=first+2; dusting=first+3;
        slate=first+4; andesite=first+6; paving=first+7;
    }

    // Plan only footprints. This keeps columns consistent across tile borders, including the secret path search.
    int spires(BitSet reserved,BitSet blocked) {
        var rng=new SplittableRandom(map.seed^0x759abc1L);
        int top=0;
        for(int z=12;z<SIZE-12;z+=12) for(int x=12;x<SIZE-12;x+=12) {
            int cx=x+rng.nextInt(-4,5),cz=z+rng.nextInt(-4,5),p=index(cx,cz);
            boolean sea=map.shore(p)<-12;
            if(sea ? rng.nextInt(6)!=0 : map.height(p)<26 || rng.nextInt(3)==0) continue;
            if(!sea && map.winter!=null && (map.clearing(p)<=1 || map.noise(cx,cz,31,203)<-.23)) continue;
            if(sea) {
                top=Math.max(top,iceberg(cx,cz,reserved));
                continue;
            }
            int tall=map.winter==null?rng.nextInt(11,28):rng.nextInt(8,21)+(map.height(p)>35?6:0);
            for(int k=0;k<4;k++) {
                int h=k==0?tall:tall*rng.nextInt(3,8)/10;
                int a=cx+(k==0?0:rng.nextInt(-4,5)),b=cz+(k==0?0:rng.nextInt(-4,5));
                double radius=Math.min(3.8,1+h*.12);
                int base=map.walkHeight(index(a,b));
                for(int u=-3;u<=3;u++) for(int v=-3;v<=3;v++) {
                    int q=index(a+u,b+v);
                    if(reserved.get(q) || blocked.get(q) || map.water(q) || map.road(q)!=0 || map.clearing(q)<=1) continue;
                    double d=Math.hypot(u,v)+.18*Math.min(Math.abs(u),Math.abs(v));
                    if(d>radius) continue;
                    int y=base+(int)Math.round(h*(1-.87*d/radius));
                    if(y<=map.walkHeight(q)) continue;
                    peaks[q]=(byte)Math.max(peaks[q],y);
                    top=Math.max(top,y+2);
                }
            }
        }
        for(int p=0;p<peaks.length;p++) if(peaks[p]!=0) blocked.set(p);
        return top;
    }

    private int iceberg(int cx,int cz,BitSet reserved) {
        int bits=hash(map.seed^0x8831L,cx,cz);
        int rx=4+bits%5,rz=3+(bits>>4)%5;
        int rise=(bits>>8)%3==0?6+(bits>>13)%7:2+(bits>>13)%4;
        if(map.winter!=null) {
            // Skip intersecting floes whole rather than cutting a vertical face along a protected edge.
            for(int z=cz-rz;z<=cz+rz;z++) for(int x=cx-rx;x<=cx+rx;x++) {
                int p=index(x,z);
                if(reserved.get(p) || map.road(p)!=0 || !map.water(p)) return SEA+1;
            }
        }
        for(int z=cz-rz;z<=cz+rz;z++) for(int x=cx-rx;x<=cx+rx;x++) {
            int p=index(x,z);
            if(reserved.get(p) || !map.water(p) || map.road(p)!=0) continue;
            double dx=(x-cx)/(double)rx,dz=(z-cz)/(double)rz;
            double rim=Math.max(Math.abs(dx),Math.abs(dz))+.18*Math.abs(dx+dz)+.24*map.noise(x,z,4,179);
            if(rim>=1) continue;
            double shelf=rim>.8?.18:rim>.57?.52:1;
            if(map.winter!=null) {
                double radial=Math.hypot(dx,dz);
                shelf=Math.clamp(1.2-radial*1.18+.24*dx+.19*map.noise(x,z,4,185),.12,1);
            }
            int y=SEA+Math.max(1,(int)Math.round(rise*shelf+map.noise(x,z,6,182)*1.5));
            peaks[p]=(byte)Math.max(peaks[p],y);
        }
        return SEA+rise+3;
    }

    private void seaIce(int[] data,int i,int p,int roll) {
        int x=x(p),z=z(p);
        var winter=map.winter;
        double field=map.fbm(x,z,26,176)+.12*map.noise(x,z,5,208);
        double crack=Math.abs(field+.16);
        boolean shoal=map.shore(p)>-6;
        int cover=field>.26 || shoal && field>.05?snow:crack<.095?blue:ice;
        int under=ice;
        if(crack<.044 && !map.bridge(p)) {
            // Solid glass over dark stone gives fissures depth without exposing water.
            cover=winter.id(GLASS);
            under=winter.id(DEPTH);
        }
        for(int h=map.height(p);h<=SEA;h++)
            data[h*256+i]=(h==SEA?cover:h==SEA-1?under:ice)*8;
        if(map.bridge(p)) data[(SEA+1)*256+i]=7*8;
        else if(cover==snow && peaks[p]==0 && field>.42 && roll<84)
            data[(SEA+1)*256+i]=dusting*8;
    }

    private int ground(int[] data,int i,int p,int roll,boolean reserved) {
        var winter=map.winter;
        int x=x(p),z=z(p),y=map.height(p);
        double patch=map.patch(p)+(roll-50)*.002;
        boolean free=!reserved && map.clearing(p)>1 && peaks[p]==0 && map.tree(p)==0;
        int surface=snow,cover=0;
        switch(winter.region[p]) {
            case CLIFF -> {
                double ridge=map.noise(x,z,19,219)+.35*patch;
                int rock=ridge<-.48?winter.id(SHALE):ridge<-.14?74:winter.id(STONE);
                data[(y-1)*256+i]=rock*8;
                data[(y-2)*256+i]=rock*8;
                if(ridge<-.21) surface=rock;
                else if(patch>.67) surface=ice;
                if(roll<32 && ridge>-.42) cover=dusting;
            }
            case TUNDRA -> {
                if(patch<-.46) surface=roll<78?winter.id(STONE):74;
                else if(patch>.5) surface=83;
                if(roll<9 && patch>.5) cover=97;
                else if(roll<18 && patch>.12) cover=dusting;
            }
            case SHORE -> {
                surface=patch<-.38?(roll<66?5:74):patch>.4?ice:snow;
                if(map.shore(p)<2 && patch>.55) surface=blue;
                if(surface==snow && roll<36) cover=dusting;
            }
            case TAIGA -> {
                if(patch<-.46) {
                    surface=patch<-.78?6:17;
                    if(roll<23) cover=89;
                    else if(roll<28) cover=winter.id(RED);
                } else if(patch>.46 && roll<76) cover=dusting;
            }
            case BLOSSOM -> {
                if(patch<-.21) {
                    surface=patch<-.64?17:83;
                    if(roll<16) cover=87;
                    else if(roll<25) cover=97;
                    else if(roll<33) cover=98;
                } else if(patch>.46 && roll<62) cover=dusting;
            }
            case RIME -> {
                if(patch<-.58) surface=patch<-.91?76:77;
                else if(patch>.68) surface=ice;
                if(roll<8 && surface==76) cover=84;
                else if(patch>.18 && roll<45) cover=dusting;
            }
            default -> {}
        }
        if(free && cover!=0) {
            if(cover==dusting && patch>.76 && x>0 && x<SIZE-1 && z>0 && z<SIZE-1
                    && map.height(p-1)==y && map.height(p+1)==y && map.height(p-SIZE)==y && map.height(p+SIZE)==y)
                cover=winter.id(DRIFT);
            data[(y+1)*256+i]=cover*8;
        }
        return surface;
    }

    void terrain(int[] data,int i,int p,int roll,boolean reserved) {
        int y=map.height(p),x=x(p),z=z(p);
        if(map.winter!=null && map.water(p)) seaIce(data,i,p,roll);
        else if(map.water(p)) {
            // Differentiate deep blue fissures, white floes and solid, non-melting sea ice.
            double floe=map.noise(x,z,15,176)+.24*map.noise(x,z,4,177);
            int cover=floe>.42?snow:Math.abs(floe)<.062?blue:ice;
            for(int h=y;h<=SEA;h++) data[h*256+i]=(h==SEA?cover:ice)*8;
            if(map.bridge(p)) data[(SEA+1)*256+i]=7*8;
        } else {
            int surface=snow;
            if(map.road(p)!=0) {
                surface=roll<55?andesite:roll<85?30:5;
                int dx=Math.abs(x-map.entrance().x()),dz=Math.abs(z-map.entrance().z());
                if(Math.max(dx,dz)<=26) surface=dx==2 || dz==1 && dx>2?slate:(dx+dz)%4==0?77:paving;
            } else if(map.winter!=null) surface=ground(data,i,p,roll,reserved);
            else if(y>=25 && map.patch(p)<-.44) surface=roll<80?1:74;
            else if(map.shore(p)<4 && map.patch(p)<0) surface=ice;
            data[y*256+i]=surface*8;
        }
        for(int h=map.walkHeight(p)+1;h<=peaks[p];h++) {
            boolean sea=map.water(p);
            boolean capped=h==peaks[p] && roll<(sea?92:37);
            int block=capped?snow:h<=map.walkHeight(p)+1 || !sea && roll<19?blue:ice;
            if(map.winter!=null && !capped) {
                double vein=map.noise(x+h*.9,z-h*.4,9,228);
                if(vein<-.58) block=blue;
                else if(!sea && vein>.64) block=h==peaks[p]?map.winter.id(FROST):77;
                else if(!sea && h==peaks[p] && roll<10) block=81;
                else if(!sea && h==peaks[p]-1 && roll<10) block=map.winter.id(LILAC);
            }
            data[h*256+i]=block*8;
        }
    }

    void snowCaps(int[] data,int i,int p) {
        if(map.winter!=null && !map.water(p)) {
            // Exposed tiers below the highest branch catch frost too.
            boolean sky=true;
            for(int j=data.length-256+i;j>(map.walkHeight(p)+1)*256;j-=256) {
                int id=data[j]>>>3;
                if(id==0) continue;
                boolean crown=id==13 || id==62 || id==67 || id==68 ||
                        id==map.winter.id(RIME) || id==map.winter.id(BLOOM);
                if(j+256<data.length && data[j+256]==0 &&
                        (sky && (crown || id==slate || id==7 || id==30 || id==12) ||
                        crown && j+768<data.length && data[j+512]==0 && data[j+768]==0))
                    data[j+256]=dusting*8;
                sky=false;
            }
            return;
        }
        for(int j=data.length-256+i;j>(map.walkHeight(p)+1)*256;j-=256) {
            int id=data[j]>>>3;
            if(id==0) continue;
            if(j+256<data.length && (id==13 || id==12 || id==slate || id==7 || id==30))
                data[j+256]=dusting*8;
            break;
        }
    }
}
