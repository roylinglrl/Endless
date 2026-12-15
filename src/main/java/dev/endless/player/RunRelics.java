package dev.endless.player;

import dev.endless.ui.UiText;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.run.RunStore;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.Codex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class RunRelics {
    private static final String HELD = "endless:run_relics";
    private static Function<ServerPlayer, RunStore.Run> activeRun = player -> null;

    // Old reward snapshots embed the complete definition. Decode them before filtering retired effects.
    public enum Kind implements StringRepresentable {
        THORNS("thorns"), FIRE_SPREAD("fire_spread"), GOLD_DAMAGE("gold_damage"), BLOOD("blood_charge"),
        STORM("chain_lightning"), FROST("frost_nova"), MARK("party_mark"), RESCUE("rescue"), LONE("lone_wolf");
        private final String id;
        Kind(String id) { this.id = id; }
        @Override public String getSerializedName() { return id; }
    }

    public sealed interface Effect permits Thorns, FireSpread, GoldDamage, Aura {
        Codec<Effect> CODEC = StringRepresentable.fromEnum(Kind::values).dispatch("type", Effect::kind,
                kind -> switch (kind) {
                    case THORNS -> Thorns.CODEC;
                    case FIRE_SPREAD -> FireSpread.CODEC;
                    case GOLD_DAMAGE -> GoldDamage.CODEC;
                    default -> Aura.codec(kind);
                });
        Kind kind();
    }

    public record Aura(Kind kind, float power, float radius) implements Effect {
        static MapCodec<Aura> codec(Kind kind) {
            return RecordCodecBuilder.mapCodec(i -> i.group(
                    Codec.floatRange(0.01f,100).fieldOf("power").forGetter(Aura::power),
                    Codec.floatRange(1,32).optionalFieldOf("radius",5f).forGetter(Aura::radius)
            ).apply(i,(power,radius) -> new Aura(kind,power,radius)));
        }
    }

    public record Thorns(float damage) implements Effect {
        static final MapCodec<Thorns> CODEC = ExtraCodecs.POSITIVE_FLOAT.fieldOf("damage").xmap(Thorns::new, Thorns::damage);
        @Override public Kind kind() { return Kind.THORNS; }
    }

    public record FireSpread(float radius, int durationTicks) implements Effect {
        static final MapCodec<FireSpread> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.floatRange(0.1F, 64).fieldOf("radius").forGetter(FireSpread::radius),
                ExtraCodecs.POSITIVE_INT.fieldOf("duration_ticks").forGetter(FireSpread::durationTicks)
        ).apply(i, FireSpread::new));
        @Override public Kind kind() { return Kind.FIRE_SPREAD; }
    }

    public record GoldDamage(float bonusPerGold, float maxBonus) implements Effect {
        static final MapCodec<GoldDamage> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ExtraCodecs.POSITIVE_FLOAT.fieldOf("bonus_per_gold").forGetter(GoldDamage::bonusPerGold),
                ExtraCodecs.POSITIVE_FLOAT.fieldOf("max_bonus").forGetter(GoldDamage::maxBonus)
        ).apply(i, GoldDamage::new));
        @Override public Kind kind() { return Kind.GOLD_DAMAGE; }
    }

    public record Definition(String name, String description, Identifier icon, Optional<Identifier> itemModel, int weight,
                             Effect effect, String bookText, int minParty, int maxParty) {
        static final MapCodec<Definition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("name").forGetter(Definition::name),
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("description").forGetter(Definition::description),
                Identifier.CODEC.fieldOf("icon").forGetter(Definition::icon),
                Identifier.CODEC.optionalFieldOf("item_model").forGetter(Definition::itemModel),
                ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("weight", 1).forGetter(Definition::weight),
                Effect.CODEC.fieldOf("effect").forGetter(Definition::effect),
                Codec.STRING.optionalFieldOf("codex_description", "").forGetter(Definition::bookText),
                Codec.intRange(1,4).optionalFieldOf("min_party",1).forGetter(Definition::minParty),
                Codec.intRange(1,4).optionalFieldOf("max_party",4).forGetter(Definition::maxParty)
        ).apply(i, Definition::new));
    }

    /** A complete copy accompanies the reward and remains with its owner when a pack changes. */
    public record Relic(Identifier id, Definition definition) {
        public static final Codec<Relic> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("id").forGetter(Relic::id),
                Definition.CODEC.forGetter(Relic::definition),
                Codec.INT.optionalFieldOf("icon_version", 0).forGetter(relic -> 1)
        ).apply(i, Relic::fromSnapshot));

        private static Relic fromSnapshot(Identifier id, Definition definition, int iconVersion) {
            if (iconVersion == 0 && definition.itemModel().isEmpty() && RelicItems.matchesLegacyIcon(id, definition.icon())
                    && UiText.isOriginal(id.toLanguageKey("endless.relic", "name"), definition.name())) {
                definition = new Definition(definition.name(), definition.description(), id, definition.itemModel(),
                        definition.weight(), definition.effect(), definition.bookText(), definition.minParty(), definition.maxParty());
            }
            return new Relic(id, definition);
        }
        public boolean active() { return definition.effect().kind() == Kind.STORM; }
        public String name() { return definition.name(); }
        public String description() { return definition.description(); }
        public Component effectText() {
            return UiText.data(id.toLanguageKey("endless.relic", "description"), description());
        }
        public String codexDescription() {
            if (!definition.bookText().isBlank()) return definition.bookText();
            return "雷电攻击命中时，电弧会传导给附近的敌人。";
        }
        public ItemStack iconStack() {
            ItemStack icon = BuiltInRegistries.ITEM.getOptional(definition.icon()).orElse(Items.BOOK).getDefaultInstance();
            definition.itemModel().ifPresent(model -> icon.set(DataComponents.ITEM_MODEL, model));
            icon.set(DataComponents.ITEM_NAME, UiText.data(id.toLanguageKey("endless.relic", "name"), name()));
            ItemUses.describeRelicIcon(icon, effectText());
            return icon;
        }
    }

    private static final Codec<List<Relic>> HELD_CODEC = Relic.CODEC.listOf();
    // Grant replaces the whole encoded list, so combat can reuse the decoded snapshot until the next pickup.
    private record Held(Tag encoded, List<Relic> relics) {}
    private static final Map<ServerPlayer, Held> heldCache = new WeakHashMap<>();

    private static final DataCatalog<Definition, List<Relic>> CATALOG =
            new DataCatalog<>("relics", Definition.CODEC.codec(), RunRelics::buildCatalog);

    private static List<Relic> buildCatalog(Map<Identifier, Definition> data) {
        var result = new ArrayList<Relic>();
        data.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            if (entry.getValue().effect().kind() != Kind.STORM) return;
            if (BuiltInRegistries.ITEM.getOptional(entry.getValue().icon()).filter(item -> item != Items.AIR).isPresent()) {
                result.add(new Relic(entry.getKey(), entry.getValue()));
            } else {
                LogUtils.getLogger().error("Invalid icon {} for relic {}", entry.getValue().icon(), entry.getKey());
            }
        });
        return List.copyOf(result);
    }

    @SubscribeEvent public static void register(AddServerReloadListenersEvent event) {
        CATALOG.register(event);
    }

    public static void init(Function<ServerPlayer, RunStore.Run> lookup) { activeRun = lookup; }
    public static RunStore.Run run(ServerPlayer player) { return activeRun.apply(player); }
    public static boolean has(ServerPlayer p, Kind kind) { return owned(p).stream().anyMatch(r -> r.definition.effect().kind()==kind); }
    public static int rank(ServerPlayer p, Identifier id) {
        return ExpeditionKit.hasKit(p) ? ExpeditionKit.backup(p).getIntOr("relic_rank."+id, 0) : 0;
    }
    public static double multiplier(ServerPlayer p, Relic r) { return 1+0.2*rank(p,r.id()); }
    public static boolean improve(ServerPlayer p, Relic r) {
        if (!owned(p).stream().anyMatch(v->v.id.equals(r.id)) || rank(p,r.id)>=3) return false;
        ExpeditionKit.backup(p).putInt("relic_rank."+r.id,rank(p,r.id)+1);
        return true;
    }

    private static void requireRun(ServerPlayer player) {
        if (run(player) == null) throw new IllegalStateException("当前没有进行中的冒险");
    }

    public static List<Relic> catalog(ServerPlayer player) {
        return CATALOG.get(player);
    }

    public static List<Relic> owned(ServerPlayer player) {
        CompoundTag saved = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        Tag encoded = saved.get(HELD);
        if (encoded == null) return List.of();
        Held cached = heldCache.get(player);
        if (cached != null && cached.encoded() == encoded) return cached.relics();
        List<Relic> relics = HELD_CODEC.parse(NbtOps.INSTANCE, encoded).result().map(list -> list.stream().filter(Relic::active).toList()).orElse(List.of());
        heldCache.put(player, new Held(encoded, relics));
        return relics;
    }

    public static List<Relic> options(ServerPlayer player, long seed, int depth, int limit) {
        var candidates = new ArrayList<>(catalog(player));
        var owned = owned(player);
        var run=run(player);
        int party=run==null ? 1 : run.initialPartySize();
        candidates.removeIf(candidate -> candidate.definition.weight() == 0
                || candidate.definition.minParty()>party || candidate.definition.maxParty()<party
                || !Research.allowed(player,"relic",candidate.id())
                || owned.stream().anyMatch(relic -> relic.id().equals(candidate.id())));
        var random = new SplittableRandom(seed ^ (run==null ? 0 : run.teamIndex(player.getUUID())*0x5bf03635ac48a135L)
                ^ (0x94d049bb133111ebL * (depth + 1L)));
        var result = new ArrayList<Relic>();
        while (result.size() < limit && !candidates.isEmpty()) {
            long roll = random.nextLong(candidates.stream().mapToLong(relic -> relic.definition.weight()).sum());
            for (var it = candidates.iterator(); it.hasNext();) {
                var relic = it.next();
                roll -= relic.definition.weight();
                if (roll < 0) {
                    result.add(relic);
                    it.remove();
                    break;
                }
            }
        }
        return List.copyOf(result);
    }

    public static boolean grant(ServerPlayer player, Relic relic) {
        requireRun(player);
        if (!relic.active()) return false;
        var held = new ArrayList<>(owned(player));
        if (held.stream().anyMatch(existing -> existing.id().equals(relic.id()))) return false;
        held.add(relic);
        CompoundTag saved = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        saved.put(HELD, HELD_CODEC.encodeStart(NbtOps.INSTANCE, held).getOrThrow());
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, saved);
        Codex.discoverRelic(player, relic.id());
        return true;
    }

    public static void clear(ServerPlayer player) {
        heldCache.remove(player);
        player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).remove(HELD);
    }

    public static void show(ServerPlayer player, AdventureDialogs dialogs, Runnable back) {
        requireRun(player);
        var body = new ArrayList<AdventureDialogs.Line>();
        for (var relic : owned(player)) {
            int rank=rank(player,relic.id());
            String key = "endless.relic."+relic.id().getNamespace()+"."+relic.id().getPath()+".";
            var text = UiText.data(key+"name",relic.name());
            if (rank>0) text.append("  +"+rank);
            text.append("\n").append(UiText.data(key+"description",relic.description()));
            body.add(new AdventureDialogs.Line(relic.iconStack(), text));
        }
        if (body.isEmpty()) body.add(new AdventureDialogs.Line(Component.translatable("endless.relic.none")));
        dialogs.openWithBody(player, "本局遗物", body, List.of(new AdventureDialogs.Button("返回", back).back()));
    }

    private RunRelics() {}
}
