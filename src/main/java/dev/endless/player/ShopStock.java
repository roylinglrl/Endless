package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.run.RunStore;
import java.util.ArrayList;
import java.util.SplittableRandom;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class ShopStock {
    private static final Codec<ItemStack> STACK = ItemStack.CODEC.validate(ItemStack::validateStrict);

    public record Offer(Identifier id, ItemStack stack, int price) {
        // Saved quotes stay in the same units as the data pack, including pre-coin shelves.
        public int coinPrice() { return DungeonCoins.price(price); }
        private static final Codec<Offer> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("id").forGetter(Offer::id),
                STACK.fieldOf("stack").forGetter(Offer::stack),
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("price").forGetter(Offer::price)
        ).apply(i, Offer::new));

        public Offer { stack = stack.copy(); }
        @Override public ItemStack stack() { return stack.copy(); }
    }

    private record Good(ItemStack stack, int price, int weight, int minParty, int maxParty) {
        private static final Codec<Good> CODEC = RecordCodecBuilder.create(i -> i.group(
                STACK.fieldOf("stack").forGetter(Good::stack),
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("price").forGetter(Good::price),
                ExtraCodecs.POSITIVE_INT.optionalFieldOf("weight", 1).forGetter(Good::weight),
                Codec.intRange(1,4).optionalFieldOf("min_party",1).forGetter(Good::minParty),
                Codec.intRange(1,4).optionalFieldOf("max_party",4).forGetter(Good::maxParty)
        ).apply(i, Good::new));
    }

    private static final DataCatalog<Good, List<Map.Entry<Identifier, Good>>> CATALOG =
            new DataCatalog<>("shop_goods", Good.CODEC, entries -> List.copyOf(entries.entrySet()));

    public static List<ItemStack> codexItems(ServerPlayer player) {
        return CATALOG.get(player).stream().map(entry -> entry.getValue().stack.copy()).toList();
    }

    private static final Codec<List<Offer>> SHELF = Offer.CODEC.listOf();
    public record Service(String name, String kind, int price, float amount) {
        static final Codec<Service> CODEC=RecordCodecBuilder.create(i->i.group(
                Codec.STRING.fieldOf("name").forGetter(Service::name), Codec.STRING.fieldOf("kind").forGetter(Service::kind),
                Codec.intRange(0,100000).fieldOf("price").forGetter(Service::price),
                Codec.floatRange(0,1000).optionalFieldOf("amount",0f).forGetter(Service::amount)
        ).apply(i,Service::new));
    }
    private static final DataCatalog<Service,Map<Identifier,Service>> SERVICES=new DataCatalog<>("shop_services",Service.CODEC,Map::copyOf);
    public static List<Map.Entry<Identifier,Service>> services(ServerPlayer p) {
        return SERVICES.get(p).entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
    }
    public static int quote(ServerPlayer p,int base) {
        var run=RunRelics.run(p);
        return run!=null && run.rule("greed") ? (int)Math.min(Integer.MAX_VALUE,(3L*base+1)/2) : base;
    }
    public static Optional<RunRelics.Relic> relicOffer(ServerPlayer p,long seed,int depth) {
        String key="shop_relic_"+depth;
        var state=ExpeditionKit.backup(p);
        if(!state.contains(key)) {
            var roll=RunRelics.options(p,seed^0x16996bb710f3be2L,depth,1);
            state.put(key, RunRelics.Relic.CODEC.listOf().encodeStart(NbtOps.INSTANCE,roll).getOrThrow());
            ExpeditionKit.savePlayer(p);
            return roll.stream().findFirst();
        }
        return RunRelics.Relic.CODEC.listOf().parse(NbtOps.INSTANCE,state.get(key)).getOrThrow().stream().filter(RunRelics.Relic::active).findFirst();
    }
    private ShopStock() {}

    @SubscribeEvent
    public static void register(AddServerReloadListenersEvent event) {
        CATALOG.register(event);
        SERVICES.register(event);
    }

    private static boolean isWeapon(ServerPlayer player, ItemStack stack) {
        if (!ArsenalItems.family(stack).isEmpty()) return true;
        return switch (RolledGear.codexGroup(player, stack)) {
            case "melee", "ranged" -> true;
            default -> false;
        };
    }

    private static boolean rollableWeapon(ServerPlayer player, ItemStack stack) {
        return isWeapon(player, stack) && stack.getMaxStackSize() == 1 && !RolledGear.isRolled(stack)
                && !RolledGear.quality(stack).equals("unique") && !RolledGear.codexGroup(player, stack).isEmpty();
    }

    private static boolean partyMatches(Good good, int party) {
        return party >= good.minParty && party <= good.maxParty;
    }

    private static Map.Entry<Identifier,Good> pick(List<Map.Entry<Identifier,Good>> pool, SplittableRandom random) {
        long ticket = random.nextLong(pool.stream().mapToLong(e -> e.getValue().weight).sum());
        for (var entry : pool) {
            ticket -= entry.getValue().weight;
            if (ticket < 0) return entry;
        }
        throw new IllegalStateException("Empty shop pool");
    }

    private static String weaponQuality(RunStore.Run run, int depth, SplittableRandom random) {
        int stage = run == null ? 1 : run.stageAt(depth);
        int lateStage = run == null || run.mode().equals("endless") ? 6
                : Math.max(3, 1 + run.stages() * 2 / 3);
        int roll = random.nextInt(100);
        if (roll < 20) return "rare";
        if (stage >= lateStage && roll < 25) return "epic";
        return "fine";
    }

    /** The shared trader uses the map seed. Personal shops pass a player-specific room stream. */
    public static Offer weapon(ServerPlayer player, int depth, SplittableRandom random) {
        var run = RunRelics.run(player);
        int party = run == null ? 1 : run.initialPartySize();
        var weapons = new ArrayList<Map.Entry<Identifier,Good>>();
        for (var entry : CATALOG.get(player)) {
            var good = entry.getValue();
            var stack = good.stack;
            if (!partyMatches(good, party) || !rollableWeapon(player, stack)) continue;
            // The guaranteed shop slot also exists in random-gear runs. Research and
            // family restrictions still apply, and other sources keep their usual rules.
            if (run != null && run.mode().equals("weapon") && !ArsenalItems.family(stack).equals(run.weaponFamily())) continue;
            if (Research.allowed(player, "item", BuiltInRegistries.ITEM.getKey(stack.getItem()))) weapons.add(entry);
        }
        // A custom shop pack may omit the player's challenge family.
        if (weapons.isEmpty()) {
            for (var item : ArsenalItems.challengeWeapons(player)) {
                var stack = item.getDefaultInstance();
                if (rollableWeapon(player, stack))
                    weapons.add(Map.entry(BuiltInRegistries.ITEM.getKey(item).withPrefix("fallback/"), new Good(stack, 6, 1, 1, 4)));
            }
        }
        if (weapons.isEmpty()) throw new IllegalStateException("没有可用的挑战武器");
        var entry = pick(weapons, random);
        var good = entry.getValue();
        String quality = weaponQuality(run, depth, random);
        int tier = run == null ? 1 : run.tierAt(depth);
        var stack = RolledGear.roll(player, good.stack.copyWithCount(1), random, "shop", quality, tier);
        return new Offer(entry.getKey(), stack, quote(player, good.price));
    }

    public static List<Offer> shelf(ServerPlayer player, long seed, int depth) {
        var backup = ExpeditionKit.backup(player);
        var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        String key = "shop_offers_" + depth;
        var run = RunRelics.run(player);
        var offers = new ArrayList<Offer>();
        if (backup.contains(key)) {
            var saved = SHELF.parse(ops, backup.get(key)).result().orElseThrow(() -> new IllegalStateException("无法读取商人货单"));
            if (backup.getBooleanOr(key + "_weapon", false)) {
                for (var offer : saved) if (!ArsenalItems.retired(offer.stack)) offers.add(offer);
                if (offers.size() == saved.size()) return saved;
            } else {
                // Keep old purchases and their receipts, including any undelivered paid goods.
                for (var offer : saved) {
                    if (ArsenalItems.retired(offer.stack)) continue;
                    if (delivered(player, depth, offer.id()) || run != null && run.purchased(player.getUUID(), depth, offer.id().toString()))
                        offers.add(offer);
                }
                for (var offer : saved) {
                    if (offers.size() >= 2) break;
                    if (!ArsenalItems.retired(offer.stack) && !isWeapon(player, offer.stack) && !offers.contains(offer)) offers.add(offer);
                }
            }
        }
        if (offers.stream().noneMatch(o -> isWeapon(player, o.stack))) {
            offers.addFirst(weapon(player, depth, ExpeditionKit.roomRandom(player, seed, 0xa1f365b79c28d04eL * (depth + 1L))));
        }

        int party = run == null ? 1 : run.initialPartySize();
        var pool = new ArrayList<>(CATALOG.get(player));
        pool.removeIf(e -> !partyMatches(e.getValue(), party) || isWeapon(player, e.getValue().stack)
                || !ArsenalItems.eligible(player, e.getValue().stack) || offers.stream().anyMatch(o -> o.id.equals(e.getKey())));
        var random = ExpeditionKit.gearRandom(player, seed ^ ((depth + 1L) * 0x9e3779b97f4a7c15L));
        var gear = ExpeditionKit.gearRandom(player, 0x5e64d89b02c373afL + depth);
        while (!pool.isEmpty() && offers.size() < 3) {
            var entry = pick(pool, random);
            pool.remove(entry);
            var good = entry.getValue();
            var stack = RolledGear.roll(player, good.stack, gear, "shop");
            if (run != null && run.rule("scarcity") && stack.getCount() > 1 && ArsenalItems.consumable(stack))
                stack.setCount(Math.max(1, stack.getCount() / 2));
            offers.add(new Offer(entry.getKey(), stack, quote(player, good.price)));
        }
        backup.put(key, SHELF.encodeStart(ops, offers).getOrThrow());
        backup.putBoolean(key + "_weapon", true);
        ExpeditionKit.savePlayer(player);
        return List.copyOf(offers);
    }

    public static boolean delivered(ServerPlayer player, int depth, Identifier id) {
        return ExpeditionKit.backup(player).getCompoundOrEmpty("shop_delivered_" + depth).getBooleanOr(id.toString(), false);
    }

    public static void markDelivered(ServerPlayer player, int depth, Identifier id) {
        var backup = ExpeditionKit.backup(player);
        String key = "shop_delivered_" + depth;
        var delivered = backup.getCompoundOrEmpty(key);
        delivered.putBoolean(id.toString(), true);
        backup.put(key, delivered);
        ExpeditionKit.savePlayer(player);
    }
}
