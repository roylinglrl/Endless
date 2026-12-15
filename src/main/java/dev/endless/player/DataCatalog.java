package dev.endless.player;

import net.minecraft.resources.FileToIdConverter;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import net.minecraft.util.ExtraCodecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

/** The world-creation screen loads JSON before the server installs item component definitions. */
public final class DataCatalog<T, R> {
    private final Map<ReloadableServerResources, Snapshot> snapshots = Collections.synchronizedMap(new WeakHashMap<>());
    private final String path;
    private final Codec<T> codec;
    private final Function<Map<Identifier, T>, R> assemble;

    public DataCatalog(String path, Codec<T> codec, Function<Map<Identifier, T>, R> assemble) {
        this.path = "endless/" + path;
        this.codec = codec;
        this.assemble = assemble;
    }

    public void register(AddServerReloadListenersEvent event) {
        var resources = event.getServerResources();
        var files = FileToIdConverter.json(path);
        event.addListener(Identifier.fromNamespaceAndPath("endless",path), new SimpleJsonResourceReloadListener<>(ExtraCodecs.JSON,files) {
            @Override protected void apply(Map<Identifier,JsonElement> entries, ResourceManager manager, ProfilerFiller profiler) {
                snapshots.put(resources,new Snapshot(entries));
            }
        });
    }

    private final class Snapshot {
        private Map<Identifier,JsonElement> files;
        private R decoded;

        Snapshot(Map<Identifier,JsonElement> files) {
            this.files = Map.copyOf(files);
        }

        synchronized R decode(MinecraftServer server) {
            if (files != null) {
                var entries = new TreeMap<Identifier,T>();
                var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
                files.forEach((id,json) -> codec.parse(ops,json)
                        .ifSuccess(entry -> entries.put(id,entry))
                        .ifError(error -> LogUtils.getLogger().error("Invalid {} entry {}: {}",path,id,error.message())));
                decoded = assemble.apply(Collections.unmodifiableMap(entries));
                files = null;
            }
            return decoded;
        }
    }

    public R get(ServerPlayer player) {
        return get(player.level().getServer());
    }

    public R get(MinecraftServer server) {
        return snapshots.get(server.getServerResources().managers()).decode(server);
    }
}
