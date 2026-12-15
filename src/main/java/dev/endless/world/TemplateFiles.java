package dev.endless.world;

import com.google.gson.*;
import dev.endless.housing.SpongeRoom;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.storage.LevelResource;

/** World-local, portable override pack. Never modify a mod jar or an installed data pack. */
final class TemplateFiles {
    static final List<String> THEMES=List.of("forest","snow_mirror","deep_mine","cursed_forest");
    static final String BASE="endless/forest_features/";
    static final String STAGES="endless/stage_templates/";
    private static final String META="""
            {"pack":{"description":"Endless · Building Studio","min_format":[129,0],"max_format":[129,0]}}
            """;

    record Entry(String theme,String pool,JsonObject config) {
        String file() { return config.get("file").getAsString(); }
        String name() { return theme+"/"+file(); }
        Identifier id() { return Identifier.fromNamespaceAndPath("endless",root(theme)+file()+".schem"); }
        boolean forest() { return theme.equals("forest"); }
        boolean scatter() { return pool.startsWith("trees/") || pool.startsWith("props/"); }
        SpongeRoom decode(ServerLevel level,InputStream in) throws IOException {
            var lookup=level.registryAccess().lookupOrThrow(Registries.BLOCK);
            return forest()?SpongeRoom.readFeature(in,lookup):SpongeRoom.readStage(in,lookup);
        }
        SpongeRoom read(ServerLevel level) throws IOException {
            IOException error=new IOException(name());
            for(var source:sources(level,level.getServer().getResourceManager(),id())) {
                try(var in=source.open()) {
                    var room=decode(level,in);
                    ForestTemplates.validate(level,this,room);
                    return room;
                } catch(IOException | RuntimeException ex) { error.addSuppressed(ex); }
            }
            throw error;
        }
    }

    static String root(String theme) {
        return theme.equals("forest")?BASE:STAGES+theme+"/";
    }
    static Path directory(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/endless").toAbsolutePath().normalize();
    }
    private static Path output(ServerLevel level,Identifier id) {
        var root=directory(level).resolve("template_pack/data/endless");
        var file=root.resolve(id.getPath()).normalize();
        if(!file.startsWith(root) || id.getPath().contains("..")) throw new IllegalArgumentException("Invalid template path");
        return file;
    }
    interface Input { InputStream open() throws IOException; }
    record Source(String sourcePackId,Input input) {
        InputStream open() throws IOException { return input.open(); }
    }
    static List<Source> sources(ServerLevel level,ResourceManager manager,Identifier id) {
        List<Source> list=new ArrayList<>();
        Path local=output(level,id);
        if(Files.isRegularFile(local)) list.add(new Source("template_pack",()->Files.newInputStream(local)));
        for(var res:manager.getResourceStack(id).reversed()) list.add(new Source(res.sourcePackId(),res::open));
        return list;
    }

    // Match the loader: the forest uses one complete manifest, other themes overlay individual pools.
    static List<Entry> catalog(ServerLevel level) throws IOException {
        var manager=level.getServer().getResourceManager();
        var result=new LinkedHashMap<String,Entry>();
        for(String theme:THEMES) {
            var pools=new LinkedHashMap<String,JsonArray>();
            var manifest=Identifier.fromNamespaceAndPath("endless",root(theme)+"library.json");
            for(var resource:manager.getResourceStack(manifest)) try(var reader=resource.openAsReader()) {
                var cfg=JsonParser.parseReader(reader).getAsJsonObject();
                if(theme.equals("forest")) {
                    pools.clear();
                    cfg.getAsJsonObject("sites").entrySet().forEach(e->pools.put(e.getKey(),e.getValue().getAsJsonArray()));
                    for(var biome:cfg.getAsJsonObject("biomes").entrySet())
                        for(String kind:List.of("trees","props"))
                            pools.put(kind+"/"+biome.getKey(),biome.getValue().getAsJsonObject().getAsJsonObject(kind).getAsJsonArray("entries"));
                } else cfg.getAsJsonObject("pools").entrySet().forEach(e->pools.put(e.getKey(),e.getValue().getAsJsonArray()));
            }
            for(var pool:pools.entrySet()) for(var cfg:pool.getValue()) {
                var entry=new Entry(theme,pool.getKey(),cfg.getAsJsonObject());
                String path=entry.file();
                if(!path.matches("[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*") || path.contains("..") || path.contains("./"))
                    throw new IOException("Invalid template name "+path);
                result.putIfAbsent(entry.name(),entry);
            }
        }
        return List.copyOf(result.values());
    }

    static void replace(Path path,byte[] data) throws IOException {
        Files.createDirectories(path.getParent());
        var temp=Files.createTempFile(path.getParent(),".studio-",".tmp");
        try {
            Files.write(temp,data);
            try { Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException unsupported) { Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }

    static void save(ServerLevel level,Entry entry,byte[] bytes) throws IOException {
        // Check the serialized result, including the actual socket positions, before touching the live file.
        ForestTemplates.validate(level,entry,entry.decode(level,new ByteArrayInputStream(bytes)));
        var target=output(level,entry.id());
        var meta=directory(level).resolve("template_pack/pack.mcmeta");
        if(!Files.exists(meta)) replace(meta,META.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var backup=directory(level).resolve("template_backups").resolve(entry.name());
        Files.createDirectories(backup);
        try(var original=sources(level,level.getServer().getResourceManager(),entry.id()).getFirst().open()) {
            Files.copy(original,backup.resolve(System.currentTimeMillis()+".schem"));
        }
        replace(target,bytes);
        ForestTemplates.invalidate(level);
    }
}
