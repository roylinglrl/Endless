package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.SplittableRandom;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import dev.endless.world.Arena;
import dev.endless.world.RoomLab;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid="endless")
public final class ArsenalItems {
    private record ChallengePool(List<Identifier> weapons,List<Identifier> armor,List<Identifier> offhand,List<Identifier> cooperative) {
        private static final Codec<List<Identifier>> IDS=Identifier.CODEC.listOf();
        static final Codec<ChallengePool> CODEC=RecordCodecBuilder.create(i->i.group(
                IDS.optionalFieldOf("weapons",List.of()).forGetter(ChallengePool::weapons),
                IDS.optionalFieldOf("armor",List.of()).forGetter(ChallengePool::armor),
                IDS.optionalFieldOf("offhand",List.of()).forGetter(ChallengePool::offhand),
                IDS.optionalFieldOf("cooperative_offhand",List.of()).forGetter(ChallengePool::cooperative)
        ).apply(i,ChallengePool::new));
    }
    private static final DataCatalog<ChallengePool,List<ChallengePool>> CHALLENGES=
            new DataCatalog<>("challenge_arsenal",ChallengePool.CODEC,data->List.copyOf(data.values()));
    @SubscribeEvent public static void reload(AddServerReloadListenersEvent event) { CHALLENGES.register(event); }
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("endless");
    public static final DeferredItem<Item> TRAIL_SWORD = ITEMS.registerSimpleItem("trail_sword",
            p -> p.sword(ToolMaterial.STONE, 3.0F, -2.4F));
    public static final DeferredItem<Item> FORESTER_AXE = ITEMS.registerSimpleItem("forester_axe",
            p -> p.axe(ToolMaterial.STONE, 7.0F, -3.2F));
    public static final DeferredItem<BowItem> SCOUT_BOW = ITEMS.registerItem("scout_bow", BowItem::new,
            p -> p.durability(384).enchantable(1).cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_ITEMS_SMALL));
    public static final DeferredItem<Item> DAGGER = melee("dagger", 1, -1.2f, -0.55);
    public static final DeferredItem<Item> GREATSWORD = melee("greatsword", 6, -3.05f, 0.4);
    public static final DeferredItem<Item> WARHAMMER = melee("warhammer", 7, -3.2f, 0);
    public static final DeferredItem<Item> SPEAR = melee("spear", 3, -2.55f, 1.65);
    public static final DeferredItem<Item> CANNON = focus("hand_cannon");
    public static final DeferredItem<Item> ARCANE_STAFF = staff("arcane_staff");
    public static final DeferredItem<Item> SPARK = scroll("spark");
    public static final DeferredItem<Item> FIREBALL = scroll("fireball");
    public static final DeferredItem<Item> RADIANCE = scroll("radiance");
    public static final DeferredItem<Item> VINES = scroll("vines");
    public static final DeferredItem<Item> STONE = scroll("stone");
    public static final DeferredItem<Item> DASH = scroll("dash");
    public static final DeferredItem<Item> STAFF = staff("runic_staff");
    public static final DeferredItem<Item> KNIFE = focus("returning_blade");
    public static final DeferredItem<Item> LIGHTNING = scroll("lightning");
    public static final DeferredItem<Item> GOLD_COIN = ITEMS.registerSimpleItem("gold_coin", p -> p.stacksTo(64));
    public static final DeferredItem<Item> RUNE = ITEMS.registerSimpleItem("tempering_rune", p -> p.stacksTo(8));
    public static final DeferredItem<BowItem> RIFT_BOW = ITEMS.registerItem("rift_bow", BowItem::new, p -> p.stacksTo(1));
    public static final DeferredItem<Item> THUNDERSPINE = melee("thunderspine", 1, -2.4f, 0);
    public static final DeferredItem<Item> STORM_PIKE = melee("storm_pike", 2, -2.6f, 1.65);
    public static final DeferredItem<Item> THUNDER_HAMMER = melee("thunder_hammer", 4, -3.2f, 0);
    public static final DeferredItem<Item> STORM_WAND = staff("storm_wand");
    public static final DeferredItem<Item> ARC_BLADE = focus("arc_blade");
    public static final DeferredItem<Item> SPARK_HEART = charm("spark_heart");
    public static final DeferredItem<Item> CURRENT_SHIELD = charm("current_shield");
    public static final DeferredItem<Item> PHASE_CONVERTER = charm("phase_converter");

    private static DeferredItem<Item> charm(String id) {
        return ITEMS.registerSimpleItem(id, p -> p.stacksTo(1).rarity(Rarity.EPIC));
    }
    // Keep old item IDs readable in inventory snapshots, without registering their gameplay.
    private static final java.util.Set<String> RETIRED = java.util.Set.of(
            "emberblade", "ruby", "sapphire", "jade", "charm_mender", "charm_ward", "scroll_frost", "scroll_mend",
            "blood_chalice", "blood_oath", "eternal_flame", "frozen_heart", "greed", "lone_wolf",
            "rescue_emblem", "thorn_mask", "vanguard_mark", "violet_crown");

    public static boolean retired(Identifier id) {
        return id.getNamespace().equals("endless") && RETIRED.contains(id.getPath());
    }

    public static boolean retired(ItemStack stack) {
        return !stack.isEmpty() && retired(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private ArsenalItems() {}

    public static void register(IEventBus bus) {
        StormState.register(bus);
        Mana.register(bus);
        SpellFlight.register(bus);
        RelicItems.register(ITEMS);
        RETIRED.stream().sorted().forEach(id -> ITEMS.registerSimpleItem(id, p -> p));
        ITEMS.register(bus);
        FeaturedItems.register(bus);
        ExpeditionCreativeTab.register(bus, ITEMS);
    }
    private static DeferredItem<Item> melee(String id, float damage, float speed, double reach) {
        var modifiers = net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE,new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, damage + ToolMaterial.IRON.attackDamageBonus(), AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED,new AttributeModifier(Item.BASE_ATTACK_SPEED_ID, speed, AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND).build();
        if (reach != 0) modifiers = modifiers.withModifierAdded(Attributes.ENTITY_INTERACTION_RANGE,
                new AttributeModifier(Identifier.fromNamespaceAndPath("endless", "reach/" + id), reach,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        if (id.equals("greatsword")) modifiers=modifiers.withModifierAdded(Attributes.SWEEPING_DAMAGE_RATIO,
                new AttributeModifier(Identifier.fromNamespaceAndPath("endless","greatsword_sweep"),.75,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        var attributes = modifiers;
        return ITEMS.registerItem(id, Item::new, p -> {
            p.sword(ToolMaterial.IRON,damage,speed).attributes(attributes);
            if (id.equals("spear") || id.equals("storm_pike"))
                p.component(DataComponents.ATTACK_ANIMATION,new SwingAnimation(SwingAnimationType.STAB,6));
            return p;
        });
    }
    private static DeferredItem<Item> focus(String name) {
        return ITEMS.registerItem(name, p -> new Item(p) {
            @Override public InteractionResult use(Level level, Player user, InteractionHand hand) {
                if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
                if (!(user instanceof ServerPlayer player)) return name.equals("arc_blade") ? InteractionResult.SUCCESS_SERVER : predictUse(level,user);
                if (name.equals("arc_blade")) return StormWeapons.useBlade(player);
                return Arcana.useWeapon(player, hand, name);
            }
        }, p -> name.equals("arc_blade") ? p.stacksTo(16) : p.durability(285));
    }
    private static DeferredItem<Item> staff(String name) {
        return ITEMS.registerItem(name, p -> new SpellItem(p, true), p -> {
            p.durability(285);
            if (!name.equals("storm_wand"))
                p.component(DataComponents.INTERACT_ANIMATION, new SwingAnimation(SwingAnimationType.STAB,5));
            return p;
        });
    }
    private static DeferredItem<Item> scroll(String spell) {
        return ITEMS.registerItem("scroll_" + spell, p -> new SpellItem(p, false), p -> p.stacksTo(8));
    }

    private static final class SpellItem extends Item {
        private final boolean staff;
        SpellItem(Properties properties, boolean staff) {
            super(properties);
            this.staff = staff;
        }
        @Override public InteractionResult use(Level level, Player user, InteractionHand hand) {
            if (staff && hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (user instanceof ServerPlayer player) return SpellCasting.use(player, hand);
            var prediction = predictUse(level,user);
            if (prediction.consumesAction() && SpellCasting.isChannel(user.getItemInHand(hand)))
                return InteractionResult.CONSUME;
            return prediction;
        }
        @Override public int getUseDuration(ItemStack stack, LivingEntity entity) {
            return SpellCasting.isChannel(stack) ? SpellCasting.CHANNEL_TICKS : 0;
        }
        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
            if (entity instanceof ServerPlayer player) SpellCasting.completeChannel(player, stack);
            return stack;
        }
    }
    private static InteractionResult predictUse(Level level, Player player) {
        return player.hasInfiniteMaterials() || level.dimension().equals(Arena.DIMENSION) || level.dimension().equals(RoomLab.DIMENSION)
                ? InteractionResult.SUCCESS_SERVER : InteractionResult.PASS;
    }
    public static boolean isCharm(ItemStack stack) { return StormWeapons.charm(stack); }
    static boolean consumable(ItemStack stack) {
        return stack.is(ARC_BLADE.get()) || stack.has(DataComponents.FOOD) || stack.has(DataComponents.POTION_CONTENTS) && !(stack.getItem() instanceof ArrowItem)
                || StaffSpells.scroll(stack) != null;
    }
    public static ItemStack craftingResult(ServerPlayer player, ItemStack result) {
        if(result.isEmpty() || !ExpeditionKit.hasKit(player) || RunRelics.run(player)==null) return result;
        if(!eligible(player,result))return ItemStack.EMPTY;
        if(RolledGear.codexGroup(player,result).isEmpty())return result;
        long acquired=ExpeditionKit.backup(player).getLongOr("equipment_crafted", 0L);
        long source=0xb5556878643ed1eL*acquired ^ BuiltInRegistries.ITEM.getKey(result.getItem()).hashCode();
        return RolledGear.roll(player,result,ExpeditionKit.gearRandom(player,source),"craft");
    }

    public static String family(ItemStack stack) {
        if (stack.is(THUNDERSPINE.get())) return "sword";
        if (stack.is(STORM_PIKE.get())) return "spear";
        if (stack.is(THUNDER_HAMMER.get())) return "hammer";
        if (stack.is(STORM_WAND.get())) return "staff";
        if (stack.is(ARC_BLADE.get())) return "throwing";
        if (stack.is(DAGGER.get())) return "dagger";
        if (stack.is(GREATSWORD.get())) return "greatsword";
        if (stack.is(WARHAMMER.get()) || stack.is(Items.MACE)) return "hammer";
        if (stack.is(SPEAR.get())) return "spear";
        if (stack.is(CANNON.get())) return "firearm";
        if (stack.is(STAFF.get()) || stack.is(ARCANE_STAFF.get())) return "staff";
        if (stack.is(KNIFE.get()) || stack.is(Items.TRIDENT)) return "throwing";
        if (stack.is(ItemTags.SWORDS)) return "sword";
        if (stack.is(ItemTags.AXES)) return "axe";
        if (stack.getItem() instanceof BowItem) return "bow";
        if (stack.getItem() instanceof CrossbowItem) return "crossbow";
        return "";
    }
    public static boolean eligible(ServerPlayer player, ItemStack stack) {
        var run = RunRelics.run(player);
        if (retired(stack) || !Research.allowed(player, "item", BuiltInRegistries.ITEM.getKey(stack.getItem()))) return false;
        if (run == null) return true;
        var family = family(stack);
        if (run.mode().equals("random_gear") && (!family.isEmpty() || !RolledGear.codexGroup(player, stack).isEmpty() || isCharm(stack))) return false;
        return !run.mode().equals("weapon") || family.isEmpty() || family.equals(run.weaponFamily());
    }
    static List<Item> challengeWeapons(ServerPlayer player) {
        var run = RunRelics.run(player);
        var weapons = CHALLENGES.get(player).stream().flatMap(pool -> pool.weapons.stream()).toList();
        return unlocked(player,weapons).stream().filter(item -> !family(item.getDefaultInstance()).isEmpty()
                && (run == null || !run.mode().equals("weapon") || family(item.getDefaultInstance()).equals(run.weaponFamily()))).toList();
    }

    public static List<StarterKits.Entry> prepareLoadout(ServerPlayer player, List<StarterKits.Entry> original, SplittableRandom random) {
        var run = RunRelics.run(player);
        if (run == null || !(run.mode().equals("weapon") || run.mode().equals("random_gear"))) return original;
        var options=CHALLENGES.get(player);
        var available = challengeWeapons(player);
        if (available.isEmpty()) throw new IllegalStateException("没有可用的挑战武器");
        var weapon = available.get(random.nextInt(available.size())).getDefaultInstance();
        var result = new ArrayList<StarterKits.Entry>();
        var occupied=new HashSet<Integer>();
        original.forEach(entry->occupied.add(entry.slot()));
        int weaponSlot = original.stream().filter(e -> !family(e.stack()).isEmpty() && e.slot()<36)
                .mapToInt(StarterKits.Entry::slot).findFirst().orElseGet(()->java.util.stream.IntStream.range(0,36)
                        .filter(i->!occupied.contains(i)).findFirst().orElseThrow(()->new IllegalStateException("挑战武器需要一个背包格")));
        result.add(new StarterKits.Entry(weaponSlot, weapon));
        boolean randomGear=run.mode().equals("random_gear");
        for (var e : original) if (e.slot()!=weaponSlot && family(e.stack()).isEmpty() && !e.stack().is(Items.ARROW)
                && !(randomGear && !RolledGear.codexGroup(player,e.stack()).isEmpty())) result.add(e);
        if (randomGear) {
            var armor=unlocked(player,options.stream().flatMap(pool->pool.armor.stream()).toList()).stream().filter(item->RolledGear.armorSlot(item.getDefaultInstance()) != null).toList();
            if(!armor.isEmpty()) {
                var piece=armor.get(random.nextInt(armor.size()));
                int index=RolledGear.armorSlot(piece.getDefaultInstance()).getIndex(net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE);
                if(result.stream().noneMatch(entry->entry.slot()==index))result.add(new StarterKits.Entry(index,new ItemStack(piece)));
            }
            if(result.stream().noneMatch(e->e.slot()==40)) {
                var ids=new ArrayList<Identifier>();
                for(var pool:options) { ids.addAll(pool.offhand); if(run.initialPartySize()>1)ids.addAll(pool.cooperative); }
                var offhands=unlocked(player,ids);
                if(!offhands.isEmpty())result.add(new StarterKits.Entry(40,new ItemStack(offhands.get(random.nextInt(offhands.size())))));
            }
        }
        return List.copyOf(result);
    }
    private static List<Item> unlocked(ServerPlayer player,List<Identifier> ids) {
        return ids.stream().distinct().filter(id->Research.allowed(player,"item",id)).map(BuiltInRegistries.ITEM::getOptional)
                .flatMap(java.util.Optional::stream).filter(item->item!=Items.AIR).toList();
    }
}
