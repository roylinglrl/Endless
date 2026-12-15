package dev.endless.world;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import static dev.endless.world.ForestMap.*;

/** Immutable compiled schematics shared by placements. The compact snapshot also pins a visit across reloads. */
public final class ForestLibrary {
    record Column(int x,int z,int bottom,int[] states) {}
    record Piece(int weight,int height,List<Column> columns) {}
    record Pool(double density,int spacing,boolean rotate,boolean mirror,List<Piece> entries) {
        Pool {
            if(!Double.isFinite(density) || density<0 || density>1 || spacing<1 || spacing>24
                    || entries.isEmpty() || entries.size()>256) throw new IllegalArgumentException("Invalid forest pool");
            entries=List.copyOf(entries);
        }
        Piece pick(int hash) {
            if(entries.size()==1) return entries.getFirst();
            int sum=0;
            for(int i=0;i<entries.size();i++) sum+=entries.get(i).weight;
            int r=hash%sum;
            for(int i=0;i<entries.size();i++) {
                var part=entries.get(i);
                if((r-=part.weight)<0) return part;
            }
            throw new IllegalStateException();
        }
    }

    final List<String> extra;
    final int nativeExtra; // Palette boundary before stage-specific schematic overrides.
    final Map<String,Pool> pools;
    final Pool[] trees=new Pool[Habitat.values().length],props=new Pool[trees.length];

    ForestLibrary(List<String> extra,Map<String,Pool> pools) {
        this(extra,pools,extra.size());
    }
    ForestLibrary(List<String> extra,Map<String,Pool> pools,int nativeExtra) {
        this.nativeExtra=nativeExtra;
        this.extra=List.copyOf(extra);
        this.pools=Collections.unmodifiableMap(new LinkedHashMap<>(pools));
        if(pools.containsKey("rail/tunnel")) return;
        for(var h:Habitat.values()) {
            var suffix=h.name().toLowerCase(Locale.ROOT);
            trees[h.ordinal()]=Objects.requireNonNull(pools.get("trees/"+suffix),suffix);
            props[h.ordinal()]=Objects.requireNonNull(pools.get("props/"+suffix),suffix);
        }
    }

    static String key(Point pt) {
        return (pt.feature()==Feature.BASIC?pt.kind().name():pt.feature().name()).toLowerCase(Locale.ROOT);
    }
    private static final class Offline {
        static final ForestLibrary INSTANCE=readResource();
        static ForestLibrary readResource() {
            try(var in=ForestLibrary.class.getResourceAsStream("/forest-library.bin")) {
                if(in==null) throw new IOException("Missing offline forest-library.bin");
                return decode(in.readAllBytes());
            } catch(IOException e) { throw new UncheckedIOException(e); }
        }
    }
    static ForestLibrary bundled() { return Offline.INSTANCE; }

    byte[] encode() {
        var bytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeInt(0x464c0002);
            out.writeShort(nativeExtra);
            out.writeShort(extra.size());
            for(String state:extra) out.writeUTF(state);
            out.writeShort(pools.size());
            for(var e:pools.entrySet()) {
                out.writeUTF(e.getKey());
                var pool=e.getValue();
                out.writeDouble(pool.density);
                out.writeByte(pool.spacing);
                out.writeBoolean(pool.rotate);
                out.writeBoolean(pool.mirror);
                out.writeShort(pool.entries.size());
                for(Piece piece:pool.entries) {
                    out.writeInt(piece.weight);
                    out.writeByte(piece.height);
                    out.writeShort(piece.columns.size());
                    for(var c:piece.columns) {
                        out.writeByte(c.x); out.writeByte(c.z); out.writeByte(c.bottom);
                        out.writeByte(c.states.length);
                        for(int id:c.states) out.writeShort(id);
                    }
                }
            }
        } catch(IOException e) { throw new UncheckedIOException(e); }
        return bytes.toByteArray();
    }

    static ForestLibrary decode(byte[] bytes) {
        try(var in=new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
            int version=in.readInt();
            if(version!=0x464c0001 && version!=0x464c0002) throw new IOException("Invalid forest library");
            int base=version==0x464c0002?in.readUnsignedShort():-1;
            var palette=new ArrayList<String>();
            for(int n=in.readUnsignedShort();n>0;n--) palette.add(in.readUTF());
            var pools=new LinkedHashMap<String,Pool>();
            for(int n=in.readUnsignedShort();n>0;n--) {
                String key=in.readUTF();
                double density=in.readDouble();
                int spacing=in.readUnsignedByte();
                boolean rotate=in.readBoolean(),mirror=in.readBoolean();
                var entries=new ArrayList<Piece>();
                for(int j=in.readUnsignedShort();j>0;j--) {
                    int weight=in.readInt(),height=in.readUnsignedByte();
                    var columns=new ArrayList<Column>();
                    for(int k=in.readUnsignedShort();k>0;k--) {
                        int x=in.readByte(),z=in.readByte(),bottom=in.readByte();
                        int[] states=new int[in.readUnsignedByte()];
                        for(int i=0;i<states.length;i++) states[i]=in.readShort();
                        columns.add(new Column(x,z,bottom,states));
                    }
                    entries.add(new Piece(weight,height,List.copyOf(columns)));
                }
                pools.put(key,new Pool(density,spacing,rotate,mirror,entries));
            }
            return new ForestLibrary(palette,pools,base<0?palette.size():base);
        } catch(IOException e) { throw new UncheckedIOException(e); }
    }
}
