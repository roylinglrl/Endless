package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.ui.Codex;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class Smithing {
    public record Recipe(String name, String action, Identifier material, int count) {
        static final Codec<Recipe> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(Recipe::name),
                Codec.STRING.fieldOf("action").forGetter(Recipe::action),
                Identifier.CODEC.fieldOf("material").forGetter(Recipe::material),
                Codec.intRange(0, 64).fieldOf("count").forGetter(Recipe::count)
        ).apply(i, Recipe::new));
        public Item item() { return BuiltInRegistries.ITEM.getOptional(material).orElse(Items.AIR); }
    }
    private static final DataCatalog<Recipe, Map<Identifier, Recipe>> RECIPES =
            new DataCatalog<>("smithing", Recipe.CODEC, Map::copyOf);
    private Smithing() {}

    @SubscribeEvent public static void register(AddServerReloadListenersEvent event) { RECIPES.register(event); }

    public static List<Recipe> recipes(ServerPlayer player) {
        return RECIPES.get(player).entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(Map.Entry::getValue).filter(recipe -> recipe.item() != Items.AIR).toList();
    }

    public static ItemStack preview(ServerPlayer player, ItemStack held, Recipe recipe) {
        if (!RolledGear.isRolled(held)) return ItemStack.EMPTY;
        long purchases = ExpeditionKit.backup(player).getLongOr("forge_count", 0L);
        return switch (recipe.action()) {
            case "upgrade" -> RolledGear.smithUpgrade(player, held).orElse(ItemStack.EMPTY);
            case "socket" -> RolledGear.socket(player, held).orElse(ItemStack.EMPTY);
            case "imprint" -> RolledGear.imprint(player, held, ExpeditionKit.gearRandom(player, 0x3be482f1L + purchases))
                    .orElse(ItemStack.EMPTY);
            case "reforge" -> RolledGear.reforge(player, held, ExpeditionKit.gearRandom(player, 0x6861a9c51L + purchases));
            case "salvage" -> ExpeditionKit.isStartingItem(held) || GemSockets.highestInstalled(held) > 0 ? ItemStack.EMPTY : new ItemStack(recipe.item(), switch (RolledGear.quality(held)) {
                case "unique" -> 6;
                case "epic" -> 5;
                case "rare" -> 4;
                case "fine" -> 3;
                default -> 2;
            });
            default -> ItemStack.EMPTY;
        };
    }

    public static void apply(ServerPlayer player, ItemStack before, Recipe recipe, Identifier relic) {
        if (!recipes(player).contains(recipe) || !ItemStack.matches(before, player.getMainHandItem()))
            throw new IllegalStateException("装备或配方已变更");
        var inventory = player.getInventory();
        int materialCount = 0;
        Item material = recipe.item();
        for (int i = 0; i < inventory.getNonEquipmentItems().size(); i++) {
            var stack = inventory.getNonEquipmentItems().get(i);
            if (i != inventory.getSelectedSlot() && stack.is(material)) materialCount += stack.getCount();
        }
        if (materialCount < recipe.count()) throw new IllegalStateException("材料不足");
        if (recipe.action().equals("relic")) {
            var owned = RunRelics.owned(player).stream().filter(r -> r.id().equals(relic)).findFirst();
            if (owned.isEmpty() || !RunRelics.improve(player, owned.get())) throw new IllegalStateException("遗物无法继续强化");
        } else {
            var output = preview(player, before, recipe);
            if (output.isEmpty()) throw new IllegalStateException("装备无法进行这项改造");
            player.setItemInHand(InteractionHand.MAIN_HAND, output);
            Codex.discoverGear(player, output);
        }
        int left = recipe.count();
        for (int i = 0; i < inventory.getNonEquipmentItems().size() && left > 0; i++) {
            var stack = inventory.getNonEquipmentItems().get(i);
            if (i == inventory.getSelectedSlot() || !stack.is(material)) continue;
            int take = Math.min(stack.getCount(), left);
            stack.shrink(take);
            left -= take;
        }
        var backup = ExpeditionKit.backup(player);
        backup.putLong("forge_count", backup.getLongOr("forge_count", 0L) + 1);
        inventory.setChanged();
        player.inventoryMenu.broadcastChanges();
        ExpeditionKit.savePlayer(player);
    }
}
