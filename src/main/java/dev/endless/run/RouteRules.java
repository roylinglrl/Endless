package dev.endless.run;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.WeakHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class RouteRules {
    private static final Identifier FILE = Identifier.fromNamespaceAndPath("endless", "endless/routes/standard.json");
    private static final Map<ReloadableServerResources, Catalog> CATALOGS = Collections.synchronizedMap(new WeakHashMap<>());

    public record Coins(int base, int bonus) {
        static final Codec<Coins> CODEC = RecordCodecBuilder.create(i -> i.group(
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("base").forGetter(Coins::base),
                ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("bonus", 0).forGetter(Coins::bonus)
        ).apply(i, Coins::new));
        public Coins {
            if (base < 0 || bonus < 0) throw new IllegalArgumentException("Gold values must be nonnegative");
        }
        public long maximum() { return (long) base + bonus; }
        int roll(SplittableRandom random) { return (int)(base + random.nextLong((long)bonus + 1)); }
    }

    /** Immutable configuration persisted alongside each new run's seed. */
    public record Pace(int stages) {
        static final Codec<Pace> CODEC = Codec.intRange(1,Campaign.MAX_STAGES)
                .fieldOf("stages").xmap(Pace::new,Pace::stages).codec();
    }
    public record Plan(Map<String, Coins> gold, Map<String,Pace> paces) {
        static final Codec<Plan> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.unboundedMap(Codec.STRING, Coins.CODEC).fieldOf("gold").forGetter(Plan::gold),
                Codec.unboundedMap(Codec.STRING, Pace.CODEC).fieldOf("paces").forGetter(Plan::paces)
        ).apply(i, Plan::new));
        public Plan {
            gold = Map.of("boss",gold.get("boss"));
            paces = paces == null ? Map.of() : Map.copyOf(paces);
        }
    }

    private static final class Catalog extends SimplePreparableReloadListener<Plan> {
        private Plan plan;
        @Override protected Plan prepare(ResourceManager resources, ProfilerFiller profiler) {
            for (var resource : resources.getResourceStack(FILE).reversed()) {
                try (var reader = resource.openAsReader()) {
                    return parse(reader);
                } catch (RuntimeException | IOException e) {
                    LogUtils.getLogger().error("Invalid route rules {} in pack {}: {}", FILE, resource.sourcePackId(), e.getMessage());
                }
            }
            var file = ModList.get().getModFileById("endless").getFile().getContents().get("data/endless/" + FILE.getPath());
            if (file == null) throw new IllegalStateException("Missing built-in route rules " + FILE);
            try (var reader = new InputStreamReader(file.open(), StandardCharsets.UTF_8)) {
                return parse(reader);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot load the built-in route rules", e);
            }
        }
        private static Plan parse(Reader reader) throws IOException {
            Plan plan = Plan.CODEC.parse(JsonOps.INSTANCE, GsonHelper.parse(reader)).getOrThrow();
            if (!plan.paces().keySet().containsAll(Campaign.PACES)) throw new IOException("Incomplete campaign paces");
            return plan;
        }
        @Override protected void apply(Plan plan, ResourceManager manager, ProfilerFiller profiler) { this.plan = plan; }
    }

    @SubscribeEvent public static void register(AddServerReloadListenersEvent event) {
        var catalog = new Catalog();
        CATALOGS.put(event.getServerResources(), catalog);
        event.addListener(Identifier.fromNamespaceAndPath("endless","routes"), catalog);
    }
    public static Plan current(MinecraftServer server) { return CATALOGS.get(server.getServerResources().managers()).plan; }
    private RouteRules() {}
}
