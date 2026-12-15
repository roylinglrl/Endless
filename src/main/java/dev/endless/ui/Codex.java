package dev.endless.ui;

import dev.endless.player.AdventureLoot;
import dev.endless.player.StarterKits;
import dev.endless.player.RolledGear;
import dev.endless.player.RunRelics;
import dev.endless.world.RoomSpawns;
import dev.endless.world.RoundCricket;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import dev.endless.client.CodexScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class Codex {
    private static final String DATA = "endless:codex";
    private static final String SAMPLES = "endless:codex_equipment";
    private static final String POWERS = "endless:codex_powers";
    private static final String ENCOUNTERED_ENTITY = "entity.";
    private static AdventureDialogs dialogs;

    public static final String CHAIN_LIGHTNING = "spell.chain_lightning";
    public static final String ROUND_CRICKET = ENCOUNTERED_ENTITY + RoundCricket.ID;

    public enum Section {
        ENEMIES("敌人"), WEAPONS("武器"), ARMOR("防具"), CHARMS("饰品"), SPELLS("法术"), SUPPLIES("补给"), AFFIXES("词条"), RELICS("遗物");
        public Component title() { return Component.translatable("endless.codex.tab."+name().toLowerCase(java.util.Locale.ROOT)); }
        public final String label;
        Section(String name) { this.label = name; }
        boolean items() { return this == WEAPONS || this == ARMOR || this == SUPPLIES || this == CHARMS || this == SPELLS; }
    }

    public record Page(String id, Section section, String name, Item item, String detail, Supplier<ItemStack> icon) {
        public Page(String id, Section section, String name, Item item, String detail) {
            this(id, section, name, item, detail, item::getDefaultInstance);
        }
        public ItemStack iconStack() { return icon.get(); }
    }

    private static final List<Page> PAGES = List.of(
            new Page("mob.husk", Section.ENEMIES, "尸壳", Items.HUSK_SPAWN_EGG, "普通据点的近战守卫。"),
            new Page("mob.elite_husk", Section.ENEMIES, "精英尸壳", Items.CHAINMAIL_CHESTPLATE, "身穿锁链胸甲，手持木剑。生命值随队伍人数增加。"),
            new Page("mob.vindicator", Section.ENEMIES, "卫道士首领", Items.VINDICATOR_SPAWN_EGG, "持石斧迎战，生命值随队伍人数增加。"),
            new Page("gear.stone_sword", Section.WEAPONS, "石剑", Items.STONE_SWORD, "近战武器，可配合副手盾牌使用。"),
            new Page("gear.bread", Section.SUPPLIES, "面包", Items.BREAD, "谷物制成的随身补给，食用后恢复饥饿值。"),
            new Page("gear.bow", Section.WEAPONS, "弓", Items.BOW, "远程武器，蓄力后消耗一支箭发射。"),
            new Page("gear.arrow", Section.SUPPLIES, "箭", Items.ARROW, "弓与弩可直接发射普通箭，也可使用随身携带的特殊箭。"),
            new Page("gear.cooked_chicken", Section.SUPPLIES, "熟鸡肉", Items.COOKED_CHICKEN, "烤制的肉类补给，食用后恢复饥饿值。"),
            new Page("gear.stone_axe", Section.WEAPONS, "石斧", Items.STONE_AXE, "近战武器，单次攻击力高，攻击间隔较长。"),
            new Page("gear.leather_helmet", Section.ARMOR, "皮帽", Items.LEATHER_HELMET, "皮革制成的头部护具。"),
            new Page("gear.baked_potato", Section.SUPPLIES, "烤马铃薯", Items.BAKED_POTATO, "烤制的马铃薯，食用后恢复饥饿值。"),
            new Page("gear.iron_sword", Section.WEAPONS, "铁剑", Items.IRON_SWORD, "前段阶段奖励 · 近战武器"),
            new Page("gear.chainmail_chestplate", Section.ARMOR, "锁链胸甲", Items.CHAINMAIL_CHESTPLATE, "前段阶段奖励 · 胸甲"),
            new Page("gear.shield", Section.ARMOR, "盾牌", Items.SHIELD, "举盾可格挡来自正面的攻击。也可能出现在前段阶段的奖励中。"),
            new Page("gear.diamond_sword", Section.WEAPONS, "钻石剑", Items.DIAMOND_SWORD, "后段阶段奖励 · 近战武器"),
            new Page("gear.iron_chestplate", Section.ARMOR, "铁胸甲", Items.IRON_CHESTPLATE, "后段阶段奖励 · 胸甲"),
            new Page("gear.iron_axe", Section.WEAPONS, "铁斧", Items.IRON_AXE, "后段阶段奖励 · 近战武器"));

    private Codex() {}

    public record KitGear(Identifier item, List<String> sources, Section section) {
        private static final StreamCodec<ByteBuf, KitGear> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, KitGear::item, ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
                KitGear::sources, ByteBufCodecs.STRING_UTF8.map(Section::valueOf, Section::name), KitGear::section, KitGear::new);
        public KitGear { sources = List.copyOf(sources); }
    }

    public record RelicPage(Identifier id, ItemStack icon, String name, String description) {
        private static final StreamCodec<RegistryFriendlyByteBuf, RelicPage> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, RelicPage::id, ItemStack.STREAM_CODEC, RelicPage::icon,
                ByteBufCodecs.STRING_UTF8, RelicPage::name, ByteBufCodecs.STRING_UTF8, RelicPage::description, RelicPage::new);
        public Page page() {
            String prefix = id.toLanguageKey("endless.codex.relic");
            return new Page("relic." + id, Section.RELICS, UiText.data(prefix+".name",name).getString(),
                    icon.getItem(), UiText.data(prefix+".detail",description).getString(), icon::copy);
        }
    }

    public record AffixPage(String key, String kind, String name, Component description, Identifier icon) {
        public AffixPage(String key, String kind, String name, String description, Identifier icon) {
            this(key, kind, name, RolledGear.CodexAffix.text(key, "detail", description), icon);
        }
        private static final StreamCodec<RegistryFriendlyByteBuf, AffixPage> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, AffixPage::key, ByteBufCodecs.STRING_UTF8, AffixPage::kind,
                ByteBufCodecs.STRING_UTF8, AffixPage::name, ComponentSerialization.STREAM_CODEC, AffixPage::description,
                Identifier.STREAM_CODEC, AffixPage::icon, AffixPage::new);
    }

    public record GearPower(Identifier item, String key) {
        private static final StreamCodec<ByteBuf, GearPower> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, GearPower::item, ByteBufCodecs.STRING_UTF8, GearPower::key, GearPower::new);
    }

    public record Snapshot(List<String> discoveries, List<KitGear> gear, List<RelicPage> relics,
                           List<AffixPage> affixes, List<GearPower> powers, long navigation, boolean revealAll,
                           List<String> enemyEntries) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless", "open_codex"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Snapshot::discoveries,
                KitGear.CODEC.apply(ByteBufCodecs.list()), Snapshot::gear, RelicPage.CODEC.apply(ByteBufCodecs.list()), Snapshot::relics,
                AffixPage.CODEC.apply(ByteBufCodecs.list()), Snapshot::affixes, GearPower.CODEC.apply(ByteBufCodecs.list()), Snapshot::powers,
                ByteBufCodecs.VAR_LONG, Snapshot::navigation, ByteBufCodecs.BOOL, Snapshot::revealAll,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Snapshot::enemyEntries, Snapshot::new);
        public Snapshot(List<String> discoveries, List<KitGear> gear, List<RelicPage> relics, List<AffixPage> affixes, List<GearPower> powers) {
            this(discoveries,gear,relics,affixes,powers,0,false,List.of());
        }
        public Snapshot {
            discoveries = List.copyOf(discoveries); gear = List.copyOf(gear); relics = List.copyOf(relics);
            affixes = List.copyOf(affixes); powers = List.copyOf(powers);
            enemyEntries = List.copyOf(enemyEntries);
        }
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    private static Page localPage(Page page) {
        String prefix = "endless.codex."+page.id();
        String title = page.section().items() ? page.item().getDefaultInstance().getHoverName().getString()
                : Component.translatableWithFallback(prefix + ".name", page.name()).getString();
        String detail = Component.translatableWithFallback(prefix + ".detail", page.detail()).getString();
        return new Page(page.id(), page.section(), title, page.item(), detail);
    }

    public static List<Page> pages(Section section, List<KitGear> gear, Set<String> discoveries) {
        if (!section.items()) return PAGES.stream().filter(page -> page.section() == section).map(Codex::localPage).toList();
        Map<Identifier, Page> byItem = new LinkedHashMap<>();
        Map<Identifier, Page> fixedPages = new LinkedHashMap<>();
        for (Page page : PAGES) {
            if (page.section().items()) fixedPages.put(BuiltInRegistries.ITEM.getKey(page.item()), localPage(page));
        }
        for (KitGear entry : gear) {
            Item item = BuiltInRegistries.ITEM.getOptional(entry.item()).orElse(null);
            if (item == null) continue;
            String source = entry.sources().isEmpty() ? "" : Component.translatable("endless.codex.loadouts", entry.sources().stream()
                    .map(label -> UiText.literal(label).getString()).collect(Collectors.joining(Component.translatable("endless.codex.separator").getString()))).getString();
            Page page = fixedPages.get(entry.item());
            if (page == null) {
                String detail = net.minecraft.network.chat.Component.translatableWithFallback(item.getDescriptionId()+".codex", "").getString();
                if (!source.isEmpty()) detail = detail.isEmpty() ? source : detail+"\n\n"+source;
                byItem.put(entry.item(), new Page(itemKey(entry.item()), entry.section(),
                        item.getDefaultInstance().getHoverName().getString(), item, detail));
            } else {
                byItem.put(entry.item(), new Page(page.id(), entry.section(), page.name(), item,
                        source.isEmpty() ? page.detail() : page.detail() + "\n\n" + source));
            }
        }
        fixedPages.forEach((id, page) -> {
            if (discoveries.contains(page.id())) byItem.putIfAbsent(id, page);
        });
        var pages = byItem.values().stream().filter(page -> page.section() == section);
        if (section == Section.SPELLS) {
            var mechanic = new Page(CHAIN_LIGHTNING, section, Component.translatable("endless.codex.spell.chain_lightning.name").getString(),
                    Items.LIGHTNING_ROD.weathering().unaffected(), Component.translatable("endless.codex.spell.chain_lightning.detail").getString());
            pages = Stream.concat(Stream.of(mechanic), pages);
        }
        return pages.toList();
    }

    public static List<Page> affixPages(List<AffixPage> affixes) {
        return affixes.stream().filter(a -> !a.kind().equals("ability")).map(a -> new Page("affix." + a.key(), Section.AFFIXES,
                RolledGear.CodexAffix.text(a.key(), "name", a.name()).getString(),
                BuiltInRegistries.ITEM.getOptional(a.icon()).orElse(Items.BOOK),
                Component.translatable("endless.codex.affix_kind."+a.kind()).getString()+"\n\n"+a.description().getString())).toList();
    }

    public static String powerDetail(Page page, List<AffixPage> affixes, List<GearPower> powers) {
        if (!page.section().items() || page.id().equals(CHAIN_LIGHTNING)) return "";
        var item = BuiltInRegistries.ITEM.getKey(page.item());
        var keys = powers.stream().filter(p -> p.item().equals(item)).map(GearPower::key).collect(Collectors.toSet());
        return affixes.stream().filter(a -> a.kind().equals("ability") && keys.contains(a.key()))
                .map(a -> Component.translatable("endless.codex.unique_power", RolledGear.CodexAffix.text(a.key(), "name", a.name())).getString()
                        + "\n" + a.description().getString()).collect(Collectors.joining("\n\n"));
    }

    public static Identifier enemyType(String key) {
        return switch (key) {
            case "mob.husk", "mob.elite_husk" -> Identifier.withDefaultNamespace("husk");
            case "mob.vindicator" -> Identifier.withDefaultNamespace("vindicator");
            default -> key.startsWith(ENCOUNTERED_ENTITY) ? Identifier.tryParse(key.substring(ENCOUNTERED_ENTITY.length())) : null;
        };
    }

    public static List<Page> enemyPages(Set<String> discoveries) {
        var pages = new ArrayList<>(PAGES.stream().filter(page -> page.section() == Section.ENEMIES).map(Codex::localPage).toList());
        // Keep the same key when the cricket is also supplied by a room pack or an existing save.
        var keys = Stream.concat(Stream.of(ROUND_CRICKET), discoveries.stream().filter(key -> key.startsWith(ENCOUNTERED_ENTITY)));
        for (String key : keys.distinct().sorted().toList()) {
            Identifier id = enemyType(key);
            if (id == null) continue;
            BuiltInRegistries.ENTITY_TYPE.getOptional(id).ifPresent(type -> {
                Item icon = SpawnEggItem.byId(type).map(holder -> holder.value()).orElse(Items.SPAWNER);
                String detail = Component.translatableWithFallback(id.toLanguageKey("endless.codex.mob") + ".detail", "—").getString();
                pages.add(new Page(key, Section.ENEMIES, type.getDescription().getString(), icon, detail));
            });
        }
        return List.copyOf(pages);
    }

    public static void init(IEventBus modBus, AdventureDialogs ui) {
        dialogs = ui;
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("8")
                .playToClient(Snapshot.TYPE, Snapshot.CODEC, (snapshot, context) -> CodexScreen.open(snapshot)));
    }

    public static void discoverStarterKit(ServerPlayer player) {
        record(player, "gear.stone_sword", "gear.bread");
    }


    public static void discoverEnemies(ServerPlayer player, List<RoomSpawns.Spawn> spawned) {
        if (!spawned.isEmpty()) record(player, spawned.stream().map(Codex::enemyKey).distinct().toArray(String[]::new));
    }

    private static String enemyKey(RoomSpawns.Spawn spawn) {
        String entity = spawn.entity().toString();
        if (entity.equals("minecraft:husk")) return spawn.profile().equals("elite") ? "mob.elite_husk" : "mob.husk";
        if (entity.equals("minecraft:vindicator") && spawn.profile().equals("boss")) return "mob.vindicator";
        return ENCOUNTERED_ENTITY + entity;
    }

    public static void discoverGear(ServerPlayer player, Item gear) {
        for (Page page : PAGES) {
            if (page.section().items() && page.item() == gear) {
                record(player, page.id());
                return;
            }
        }
        record(player, itemKey(BuiltInRegistries.ITEM.getKey(gear)));
    }

    public static void discoverGear(ServerPlayer player, ItemStack stack) {
        discoverGear(player, stack.getItem());
        dev.endless.player.ExpeditionReport.recordItem(player,stack);
        var keys = RolledGear.isRolled(stack) ? RolledGear.discoveredAffixes(player, stack)
                : AdventureLoot.legacyDiscoveredAffixes(player, stack);
        if (!keys.isEmpty()) recordAffixes(player, stack, keys, abilityKeys(player));
    }

    private static Set<String> abilityKeys(ServerPlayer player) {
        return RolledGear.codexAffixes(player).stream().filter(a -> a.kind().equals("ability"))
                .map(RolledGear.CodexAffix::key).collect(Collectors.toSet());
    }

    private static void recordAffixes(ServerPlayer player, ItemStack stack, List<String> keys, Set<String> abilities) {
        var persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var seen = persistent.getCompoundOrEmpty(DATA);
        var powers = persistent.getCompoundOrEmpty(POWERS);
        var item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        var itemPowers = powers.getCompoundOrEmpty(item);
        for (String key : keys) {
            if (abilities.contains(key)) itemPowers.putBoolean(key, true);
            else seen.putBoolean("affix." + key, true);
        }
        if (!itemPowers.isEmpty()) {
            powers.put(item, itemPowers);
            persistent.put(POWERS, powers);
        }
        persistent.put(DATA, seen);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persistent);
    }

    public static void discoverRelic(ServerPlayer player, Identifier id) { record(player, "relic." + id); }

    public static Map<String,String> discoveries(ServerPlayer p) {
        var seen=p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompoundOrEmpty(DATA);
        Map<String,String> names=new java.util.TreeMap<>();
        for (Page page : PAGES) if (seen.getBooleanOr(page.id(), false)) names.put(page.id(),page.name());
        var powers = p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompoundOrEmpty(POWERS);
        for (var a : RolledGear.codexAffixes(p)) {
            if (seen.getBooleanOr("affix."+a.key(), false)) names.put("affix."+a.key(),a.name());
            if (!a.kind().equals("ability")) continue;
            for (String gear : powers.keySet()) {
                if (!powers.getCompoundOrEmpty(gear).getBooleanOr(a.key(), false)) continue;
                var id = Identifier.tryParse(gear);
                if (id != null) BuiltInRegistries.ITEM.getOptional(id).ifPresent(item ->
                        names.put("power."+gear+"."+a.key(), item.getDefaultInstance().getHoverName().getString()+" · "+a.name()));
            }
        }
        for (var a : AdventureLoot.legacyCodexAffixes(p)) if (seen.getBooleanOr("affix."+a.key(), false)) names.put("affix."+a.key(),a.name());
        for (var relic : RunRelics.catalog(p)) if (seen.getBooleanOr("relic."+relic.id(), false)) names.put("relic."+relic.id(),relic.name());
        for (var page : enemyPages(seen.keySet())) if (seen.getBooleanOr(page.id(), false)) names.put(page.id(),page.name());
        for (String key:seen.keySet()) if (key.startsWith("item.") && seen.getBooleanOr(key, false)) {
            var id=Identifier.tryParse(key.substring(5));
            if (id!=null) BuiltInRegistries.ITEM.getOptional(id).ifPresent(i->names.put(key,i.getDefaultInstance().getHoverName().getString()));
        }
        return names;
    }

    private static String itemKey(Identifier id) { return "item." + id; }

    private static void record(ServerPlayer player, String... ids) {
        var data = player.getPersistentData();
        CompoundTag kept = data.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        CompoundTag codex = kept.getCompoundOrEmpty(DATA);
        for (String id : ids) codex.putBoolean(id, true);
        kept.put(DATA, codex);
        data.put(Player.PERSISTED_NBT_TAG, kept);
    }

    public static void open(ServerPlayer player) { open(player, null); }

    public static void open(ServerPlayer player, Runnable back) {
        var persistent = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var affixes = Stream.concat(RolledGear.codexAffixes(player).stream(), AdventureLoot.legacyCodexAffixes(player).stream()).distinct().map(a ->
                new AffixPage(a.key(), a.kind(), a.name(), a.description(), a.icon())).toList();
        var abilities = affixes.stream().filter(a -> a.kind().equals("ability")).map(AffixPage::key).collect(Collectors.toSet());
        var legacy = persistent.getCompoundOrEmpty(SAMPLES);
        for (String key : legacy.keySet()) {
            var stack = dev.endless.player.SavedStacks.read(player,legacy.getCompoundOrEmpty(key));
            if (stack.isEmpty()) continue;
            // Older books only saved the last sample's display components. Keep them local so a returning pack can match them.
            var keys = RolledGear.legacyAffixes(player, stack);
            if (!keys.isEmpty()) recordAffixes(player, stack, keys, abilities);
        }
        var seen = persistent.getCompoundOrEmpty(DATA);
        var gear = new ArrayList<>(kitGear(player));
        var kitItems = gear.stream().map(KitGear::item).collect(Collectors.toSet());
        Stream.of(AdventureLoot.codexItems(player), dev.endless.player.ShopStock.codexItems(player),
                        dev.endless.world.DungeonDrops.codexItems(player), dev.endless.player.Research.creativeVariants(player)).flatMap(List::stream)
                .forEach(stack -> {
                    var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                    if (kitItems.add(id)) gear.add(new KitGear(id,List.of(),itemSection(player,stack)));
                });
        var discovered = seen.keySet().stream().filter(key -> seen.getBooleanOr(key, false)).sorted().toList();
        for (String key : discovered) {
            if (!key.startsWith("item.")) continue;
            var id = Identifier.tryParse(key.substring("item.".length()));
            if (id != null && !dev.endless.player.ArsenalItems.retired(id) && !kitItems.contains(id)) BuiltInRegistries.ITEM.getOptional(id).ifPresent(item ->
                    gear.add(new KitGear(id, List.of(), itemSection(player, item.getDefaultInstance()))));
        }
        var relics = RunRelics.catalog(player).stream()
                .map(relic -> new RelicPage(relic.id(), relic.iconStack(), relic.name(), relic.codexDescription())).toList();
        var powers = new ArrayList<GearPower>();
        var savedPowers = persistent.getCompoundOrEmpty(POWERS);
        for (String item : savedPowers.keySet()) {
            var id = Identifier.tryParse(item);
            if (id == null) continue;
            for (String key : savedPowers.getCompoundOrEmpty(item).keySet()) {
                if (abilities.contains(key)) powers.add(new GearPower(id, key));
            }
        }
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        long pageId = dialogs.external(player, back);
        var enemies = RoomSpawns.configuredEnemies(player.level().getServer()).stream().map(Codex::enemyKey).distinct().toList();
        PacketDistributor.sendToPlayer(player, new Snapshot(discovered, gear, relics, affixes, powers,
                back == null ? -pageId : pageId, dev.endless.ModAdmin.enabled(player), enemies));
    }

    private static Section itemSection(ServerPlayer player, ItemStack stack) {
        if (dev.endless.player.ArsenalItems.isCharm(stack)) return Section.CHARMS;
        if (!dev.endless.player.ArsenalItems.family(stack).isEmpty()) return Section.WEAPONS;
        var itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId.getNamespace().equals("endless") && itemId.getPath().startsWith("scroll_")) return Section.SPELLS;
        return switch (RolledGear.codexGroup(player, stack)) {
            case "melee", "ranged" -> Section.WEAPONS;
            case "armor", "shield" -> Section.ARMOR;
            default -> {
                if (stack.is(Items.TRIDENT) || stack.is(Items.MACE) || stack.getItem() instanceof ProjectileWeaponItem) yield Section.WEAPONS;
                var equipable = stack.get(DataComponents.EQUIPPABLE);
                if (equipable != null && equipable.slot().isArmor()) yield Section.ARMOR;
                yield Section.SUPPLIES;
            }
        };
    }

    private static List<KitGear> kitGear(ServerPlayer player) {
        Map<Identifier, LinkedHashSet<String>> sources = new LinkedHashMap<>();
        Map<Identifier, Section> sections = new LinkedHashMap<>();
        for (var kit : StarterKits.list(player)) {
            for (var entry : kit.entries()) {
                var stack = entry.stack();
                Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                sections.computeIfAbsent(id, ignored -> itemSection(player, stack));
                sources.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).add(kit.name());
            }
        }
        return sources.entrySet().stream().map(e -> new KitGear(e.getKey(), List.copyOf(e.getValue()), sections.get(e.getKey()))).toList();
    }
}
