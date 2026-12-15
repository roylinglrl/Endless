package dev.endless.player;

import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.living.LivingGetProjectileEvent;

@EventBusSubscriber(modid = "endless")
public final class ExpeditionEquipment {
    private static final TagKey<Item> WITHOUT_WEAR = TagKey.create(Registries.ITEM, Identifier.parse("endless:without_wear"));
    private static volatile Set<Item> protectedItems = Set.of();

    private ExpeditionEquipment() {}

    @SubscribeEvent
    public static void loadTags(TagsUpdatedEvent event) {
        if (event.shouldUpdateStaticData()) {
            protectedItems = event.getRegistries().lookupOrThrow(Registries.ITEM).get(WITHOUT_WEAR).stream()
                    .flatMap(HolderSet::stream).map(Holder::value).collect(Collectors.toUnmodifiableSet());
        }
    }

    public static boolean withoutWear(ItemStack stack) {
        return protectedItems.contains(stack.getItem()) || stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem
                || stack.getItem() instanceof ShieldItem || RolledGear.armorSlot(stack) != null || RolledGear.isRolled(stack);
    }

    static void removeWear(ItemStack stack) {
        stack.remove(DataComponents.DAMAGE);
        stack.remove(DataComponents.MAX_DAMAGE);
    }

    @SubscribeEvent
    public static void projectile(LivingGetProjectileEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        Item weapon = event.getProjectileWeaponItemStack().getItem();
        if (!(weapon instanceof BowItem || weapon instanceof CrossbowItem)) return;
        var selected = event.getProjectileItemStack();
        var shot = selected.isEmpty() ? new ItemStack(Items.ARROW) : selected.copyWithCount(1);
        shot.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
        event.setProjectileItemStack(shot);
    }

    static ItemStack migrateWear(ItemStack stack) {
        if (!RolledGear.isRolled(stack) || !stack.has(DataComponents.MAX_DAMAGE) && !stack.has(DataComponents.DAMAGE))
            return stack;
        var result = stack.copy();
        removeWear(result);
        var roll = RolledGear.read(result);
        var stats = roll.getCompoundOrEmpty("stats");
        if (!stats.contains("durability")) return result;
        int durability = stats.getIntOr("durability", 0);
        stats.remove("durability");
        var lines = new ArrayList<>(result.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        for (int index = 0; index < lines.size(); index++) {
            var contents = lines.get(index).getContents();
            if (!(contents instanceof TranslatableContents text && text.getKey().equals("endless.gear.durability"))
                    && !(contents instanceof PlainTextContents literal && literal.text().equals("耐久：" + durability))) continue;
            lines.remove(index);
            result.set(DataComponents.LORE, new ItemLore(lines));
            for (var entry : roll.getListOrEmpty(LinkedAffixRolls.ENTRIES)) {
                if (entry instanceof CompoundTag row && row.getIntOr("line", -1) > index)
                    row.putInt("line", row.getIntOr("line", -1) - 1);
            }
            break;
        }
        RolledGear.setRoll(result, roll);
        return result;
    }
}
