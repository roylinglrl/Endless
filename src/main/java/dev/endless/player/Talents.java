package dev.endless.player;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.run.RunStore;
import dev.endless.world.Arena;
import dev.endless.world.Hub;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class Talents {
    private static final String SNAPSHOT = "endless:talent_bonuses";
    private static final String RANKS = "endless:talent_ranks";
    private static final Identifier MODIFIER = Identifier.fromNamespaceAndPath("endless", "expedition_talents");

    public record Node(String name, Item icon, Holder<Attribute> attribute, double bonus, List<Integer> costs,
                       Map<String, Integer> requires, String effect) {
        private static final Codec<String> NODE_ID = Identifier.CODEC.xmap(Identifier::toString, Identifier::parse);
        private static final Codec<Integer> COST = Codec.DOUBLE.comapFlatMap(value ->
                value >= 0 && value <= Integer.MAX_VALUE && value == Math.rint(value)
                        ? DataResult.success(value.intValue()) : DataResult.error(() -> "Expected a whole nonnegative cost"),
                Integer::doubleValue);
        private static final Codec<Integer> RANK = COST.validate(value -> value >= 1 && value <= RunStore.TALENT_POINT_LIMIT
                ? DataResult.success(value) : DataResult.error(() -> "Invalid prerequisite rank"));
        private static final Codec<Node> CODEC = RecordCodecBuilder.<Node>create(i -> i.group(
                ExtraCodecs.NON_EMPTY_STRING.fieldOf("name").forGetter(Node::name),
                BuiltInRegistries.ITEM.byNameCodec().fieldOf("icon").forGetter(Node::icon),
                Attribute.CODEC.fieldOf("attribute").forGetter(Node::attribute),
                Codec.DOUBLE.fieldOf("bonus_per_rank").forGetter(Node::bonus),
                COST.listOf(1, RunStore.TALENT_POINT_LIMIT).fieldOf("costs").forGetter(Node::costs),
                Codec.unboundedMap(NODE_ID, RANK)
                        .optionalFieldOf("requires", Map.of()).forGetter(Node::requires),
                Codec.STRING.optionalFieldOf("effect", "attribute").forGetter(Node::effect)
        ).apply(i, Node::new)).validate(node -> {
            if (node.name.isBlank() || node.icon == Items.AIR || !Double.isFinite(node.bonus * RunStore.TALENT_POINT_LIMIT)
                    || node.bonus <= 0) return DataResult.error(() -> "Expected a name, icon and positive finite bonus");
            if (!List.of("attribute","loot","conversion").contains(node.effect) || !DefaultAttributes.getSupplier(EntityTypes.PLAYER).hasAttribute(node.attribute))
                return DataResult.error(() -> "Player does not support this attribute");
            return DataResult.success(node);
        });

        public Node {
            costs = List.copyOf(costs);
            requires = Map.copyOf(requires);
        }
    }

    private static final DataCatalog<Node, Map<String, Node>> CATALOG = new DataCatalog<>("talents", Node.CODEC, Talents::buildTree);

    private static Map<String, Node> buildTree(Map<Identifier, Node> data) {
        var pending = new TreeMap<>(data);
        var available = new LinkedHashMap<String, Node>();
        // A node is reachable only after all of its parents are reachable at the specified ranks.
        while (!pending.isEmpty()) {
            var ready = pending.entrySet().stream().filter(entry -> entry.getValue().requires().entrySet()
                    .stream().allMatch(parent -> available.containsKey(parent.getKey())
                            && available.get(parent.getKey()).costs().size() >= parent.getValue())).toList();
            if (ready.isEmpty()) break;
            for (var entry : ready) available.put(entry.getKey().toString(), entry.getValue());
            pending.keySet().removeIf(id -> available.containsKey(id.toString()));
        }
        if (!pending.isEmpty()) LogUtils.getLogger().error("Unreachable talents (missing, unattainable or cyclic prerequisites): {}", pending.keySet());
        return Collections.unmodifiableMap(available);
    }

    @SubscribeEvent public static void register(AddServerReloadListenersEvent event) {
        CATALOG.register(event);
    }

    public static Map<String, Node> nodes(ServerPlayer player) {
        return CATALOG.get(player);
    }

    public static void requireCamp(ServerPlayer player, RunStore store) {
        if (!player.isAlive() || !Hub.inCamp(player) || store.active(player.getUUID()) != null)
            throw new IllegalStateException("请先返回无尽主城");
    }

    private static final String TREE = "endless:expedition_tree";

    public static TalentTree tree(ServerPlayer player) {
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        int[] ids = data.getIntArray(TREE).orElseGet(() -> new int[0]);
        return new TalentTree(java.util.Arrays.stream(ids).boxed().toList());
    }

    public static TalentTree change(ServerPlayer player, RunStore store, int id, boolean learn) {
        requireCamp(player, store);
        var tree = tree(player);
        if (learn ? tree.learn(id) : tree.refund(id)) {
            var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
            data.putIntArray(TREE, tree.learned().stream().mapToInt(Integer::intValue).toArray());
            player.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
        }
        return tree;
    }

    /** Existing bonuses remain read-only and separate from the new tree. */
    private static Map<String, Integer> ranks(ServerPlayer player, RunStore store) {
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (!data.getCompound(RANKS).isPresent()) return store.legacyTalentRanks(player.getUUID());
        var saved = data.getCompoundOrEmpty(RANKS);
        var ranks = new TreeMap<String, Integer>();
        saved.keySet().forEach(id -> ranks.put(id, saved.getIntOr(id, 0)));
        return ranks;
    }

    /** A run keeps its attribute amounts across data-pack reloads and player reconnects. */
    public static void apply(ServerPlayer player, RunStore store) {
        var run = store.active(player.getUUID());
        if (run == null || !player.level().dimension().equals(Arena.DIMENSION)) {
            clear(player);
            return;
        }
        var data = player.getPersistentData();
        var snapshot = data.getCompoundOrEmpty(SNAPSHOT);
        var amounts = snapshot.getCompoundOrEmpty("attributes");
        if (!snapshot.contains("slot") || snapshot.getIntOr("slot", 0) != run.slot()) {
            modifiers(player, amounts, false);
            amounts = new CompoundTag();
            snapshot = new CompoundTag();
            var catalog = nodes(player);
            for (var rank : ranks(player, store).entrySet()) {
                Node node = catalog.get(rank.getKey());
                if (node == null) continue;
                if (!node.effect.equals("attribute")) {
                    snapshot.putDouble(node.effect, snapshot.getDoubleOr(node.effect, 0.0) + node.bonus() * Math.min(rank.getValue(), node.costs().size()));
                    continue;
                }
                String attribute = BuiltInRegistries.ATTRIBUTE.getKey(node.attribute().value()).toString();
                amounts.putDouble(attribute, amounts.getDoubleOr(attribute, 0.0) + node.bonus() * Math.min(rank.getValue(), node.costs().size()));
            }
            snapshot.putInt("slot", run.slot());
            snapshot.put("attributes", amounts);
            data.put(SNAPSHOT, snapshot);
        }
        modifiers(player, amounts, true);
    }

    public static void clear(ServerPlayer player) {
        var data = player.getPersistentData();
        if (!data.contains(SNAPSHOT)) return;
        modifiers(player, data.getCompoundOrEmpty(SNAPSHOT).getCompoundOrEmpty("attributes"), false);
        data.remove(SNAPSHOT);
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
    }

    public static double lootBonus(ServerPlayer p) {
        return Math.clamp(p.getPersistentData().getCompoundOrEmpty(SNAPSHOT).getDoubleOr("loot", 0.0), 0, 0.25);
    }
    public static double conversionBonus(ServerPlayer p) {
        return Math.clamp(p.getPersistentData().getCompoundOrEmpty(SNAPSHOT).getDoubleOr("conversion", 0.0), 0, 0.25);
    }

    private static void modifiers(ServerPlayer player, CompoundTag amounts, boolean apply) {
        for (String key : amounts.keySet()) {
            var id = Identifier.tryParse(key);
            if (id == null) continue;
            var holder = BuiltInRegistries.ATTRIBUTE.get(id);
            if (holder.isEmpty() && id.getNamespace().equals("minecraft")) {
                var legacyPath = id.getPath().replaceFirst("^(generic|player|zombie)\\.", "");
                holder = BuiltInRegistries.ATTRIBUTE.get(id.withPath(legacyPath));
            }
            var attribute = holder.map(player::getAttribute).orElse(null);
            if (attribute == null) continue;
            if (apply) {
                var modifier = new AttributeModifier(MODIFIER, amounts.getDoubleOr(key, 0.0), AttributeModifier.Operation.ADD_VALUE);
                if (!modifier.equals(attribute.getModifier(MODIFIER))) attribute.addOrUpdateTransientModifier(modifier);
            } else {
                attribute.removeModifier(MODIFIER);
            }
        }
    }

    private Talents() {}
}
