package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.run.RunStore;
import dev.endless.ui.UiText;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class Research {
    public record Entry(String name, String kind, Identifier target, int price, boolean blueprint, Optional<Item> blueprintItem) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("name").forGetter(Entry::name),
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("kind").forGetter(Entry::kind),
                Identifier.CODEC.fieldOf("target").forGetter(Entry::target),
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("price").forGetter(Entry::price),
                Codec.BOOL.optionalFieldOf("blueprint", false).forGetter(Entry::blueprint),
                KeepsakeDrops.ITEM.optionalFieldOf("blueprint_item").forGetter(Entry::blueprintItem)).apply(i, Entry::new));
    }
    public record Commission(String name, String metric, int goal, int emeralds) {
        static final Codec<Commission> CODEC = RecordCodecBuilder.create(i -> i.group(
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("name").forGetter(Commission::name),
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("metric").forGetter(Commission::metric),
                ExtraCodecs.POSITIVE_INT.fieldOf("goal").forGetter(Commission::goal),
                ExtraCodecs.POSITIVE_INT.fieldOf("emeralds").forGetter(Commission::emeralds)).apply(i, Commission::new));
    }
    private static final DataCatalog<Entry, Map<Identifier,Entry>> ENTRIES =
            new DataCatalog<>("research", Entry.CODEC, Collections::unmodifiableMap);
    private static final DataCatalog<Commission, Map<Identifier,Commission>> JOBS =
            new DataCatalog<>("commissions", Commission.CODEC, Collections::unmodifiableMap);
    private static final String KEY = "endless:progress";
    static final String TOKEN = "endless:keepsake";

    @SubscribeEvent public static void register(AddServerReloadListenersEvent event) {
        ENTRIES.register(event);
        JOBS.register(event);
        KeepsakeDrops.register(event);
    }
    public static Map<Identifier,Entry> entries(ServerPlayer p) { return ENTRIES.get(p); }
    public static Map<Identifier,Commission> jobs(ServerPlayer p) { return JOBS.get(p); }
    public static CompoundTag account(ServerPlayer p) {
        var root = p.getPersistentData();
        if (!root.contains(Player.PERSISTED_NBT_TAG)) root.put(Player.PERSISTED_NBT_TAG, new CompoundTag());
        var persist = root.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (!persist.contains(KEY)) persist.put(KEY, new CompoundTag());
        return persist.getCompoundOrEmpty(KEY);
    }
    static CompoundTag section(CompoundTag tag, String key) {
        if (!tag.contains(key)) tag.put(key, new CompoundTag());
        return tag.getCompoundOrEmpty(key);
    }
    public static boolean allowed(ServerPlayer p, String kind, Identifier id) {
        var flags = account(p).getCompoundOrEmpty("unlocks");
        return entries(p).entrySet().stream().filter(e -> e.getValue().kind.equals(kind) && e.getValue().target.equals(id))
                .allMatch(e -> flags.getBooleanOr(e.getKey().toString(),false));
    }
    public static boolean researched(ServerPlayer p, Identifier id) {
        return account(p).getCompoundOrEmpty("unlocks").getBooleanOr(id.toString(), false);
    }
    public static boolean hasBlueprint(ServerPlayer p, Identifier id) {
        return account(p).getCompoundOrEmpty("collection").contains(id.toString());
    }
    public static void buy(ServerPlayer p, RunStore store, Identifier id, Entry shown) {
        Talents.requireCamp(p, store);
        if (entries(p).get(id) != shown || researched(p,id)) throw new IllegalStateException("研究项目已变更");
        if (shown.blueprint && !hasBlueprint(p, id)) throw new IllegalStateException("尚未带回蓝图");
        Emeralds.spend(p, store, shown.price, () -> section(account(p), "unlocks").putBoolean(id.toString(), true));
    }

    public static ItemStack keepsake(ServerPlayer p, String source, long seed) {
        var table = KeepsakeDrops.forSource(p, source);
        var random = new SplittableRandom(seed);
        var options = entries(p).entrySet().stream().filter(e -> e.getValue().blueprint && !hasBlueprint(p,e.getKey())).toList();
        if (!options.isEmpty() && table.blueprintChance().roll(random)) {
            var choice = options.get(random.nextInt(options.size()));
            return blueprint(table, choice.getKey(), choice.getValue());
        }
        return keepsake(table);
    }
    private static ItemStack keepsake(KeepsakeDrops.Table table) {
        var stack = new ItemStack(table.item());
        if (BuiltInRegistries.ITEM.getKey(table.item()).equals(table.id())
                && UiText.isOriginal(table.item().getDescriptionId(), table.name()))
            return token(stack, table.id().toString(), null);
        return token(stack, table.id().toString(), UiText.literal(table.name()));
    }
    private static ItemStack blueprint(KeepsakeDrops.Table table, Identifier id, Entry entry) {
        var item = table.blueprintItem().or(() -> entry.blueprintItem()).orElse(Items.PAPER);
        var stack = new ItemStack(item);
        if (BuiltInRegistries.ITEM.getKey(item).equals(id.withSuffix("_blueprint"))
                && UiText.isOriginal(id.getNamespace() + ".data.research." + id.getPath().replace('/', '.'), entry.name()))
            return token(stack, id.toString(), null);
        return token(stack, id.toString(),
                Component.translatable("endless.keepsake.blueprint", UiText.literal(entry.name())));
    }
    public static List<ItemStack> creativeVariants(ServerPlayer player) {
        var items = ItemStackLinkedSet.createTypeAndComponentsSet();
        for (var table : KeepsakeDrops.variants(player)) {
            items.add(keepsake(table));
            if (table.blueprintChance().success() > 0) entries(player).forEach((id, entry) -> {
                if (entry.blueprint()) items.add(blueprint(table, id, entry));
            });
        }
        return List.copyOf(items);
    }
    private static ItemStack token(ItemStack item, String id, Component name) {
        if (name != null) item.set(DataComponents.CUSTOM_NAME, name);
        CustomData.update(DataComponents.CUSTOM_DATA, item, data -> {
            data.putString(TOKEN, id);
            // A pack may deliberately issue a marked vanilla carrier even after the ID migration.
            if (LegacyRewardItems.keepsakeReplacement(item, id) != null) data.putBoolean(LegacyRewardItems.PACK_ITEM, true);
        });
        return item;
    }
    static String tokenId(ItemStack stack) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        return data.contains(TOKEN) ? data.copyTag().getStringOr(TOKEN, "") : "";
    }
    static void keep(ServerPlayer player, ItemStack stack) {
        var account = account(player);
        String id = tokenId(stack);
        section(account, "collection").putString(id, stack.getHoverName().getString());
        var held = section(account, "souvenirs");
        var record = section(held, id);
        record.put("item", SavedStacks.save(player,stack.copyWithCount(1)));
        record.putInt("quantity", Math.addExact(record.getIntOr("quantity", 0), stack.getCount()));
    }
    public static void withdraw(ServerPlayer p, RunStore store, String id) {
        Talents.requireCamp(p, store);
        var record = account(p).getCompoundOrEmpty("souvenirs").getCompoundOrEmpty(id);
        int left = record.getIntOr("quantity", 0);
        var template = SavedStacks.read(p,record.get("item"));
        if (left <= 0 || template.isEmpty()) throw new IllegalStateException("已领取");
        var stack = template.copyWithCount(Math.min(left,template.getMaxStackSize()));
        int issued = stack.getCount();
        p.getInventory().add(stack);
        issued -= stack.getCount();
        if (issued == 0) throw new IllegalStateException("背包空间不足");
        record.putInt("quantity", left - issued);
        ExpeditionKit.savePlayer(p);
    }
    public static void accept(ServerPlayer p, RunStore store, Identifier id) {
        Talents.requireCamp(p, store);
        var job = jobs(p).get(id);
        if (job == null || !allowed(p,"quest",id)) throw new IllegalStateException("委托未开放");
        var account = account(p);
        if (account.contains("job")) throw new IllegalStateException("已有进行中的委托");
        var active = new CompoundTag();
        active.putString("id", id.toString()); active.putString("name",job.name);
        active.putString("metric",job.metric); active.putInt("goal",job.goal); active.putInt("pay",job.emeralds);
        account.put("job",active);
        ExpeditionKit.savePlayer(p);
    }
    public static void progress(ServerPlayer p, String metric, int amount) {
        var job = account(p).getCompoundOrEmpty("job");
        if (amount > 0 && metric.equals(job.getStringOr("metric", "")))
            job.putInt("done",(int)Math.min(job.getIntOr("goal", 0), (long)job.getIntOr("done", 0)+amount));
    }
    public static void redeemJob(ServerPlayer p, RunStore store) {
        Talents.requireCamp(p,store);
        var account = account(p);
        var job = account.getCompoundOrEmpty("job");
        if (job.isEmpty() || job.getIntOr("done", 0) < job.getIntOr("goal", 0)) throw new IllegalStateException("委托尚未完成");
        Emeralds.credit(p,job.getIntOr("pay", 0));
        account.remove("job");
        ExpeditionKit.savePlayer(p);
        Emeralds.collect(p,store);
    }
    private Research() {}
}
