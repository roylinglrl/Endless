package dev.endless.player;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.apache.commons.lang3.mutable.MutableBoolean;

@EventBusSubscriber(modid = "endless")
final class LegacyRewardItems {
    static final String PACK_ITEM = "endless:configured_carrier";

    static Item keepsakeReplacement(ItemStack stack, String token) {
        return switch (token) {
            case "endless:wayfarer_crystal" -> stack.is(Items.AMETHYST_SHARD) ? FeaturedItems.WAYFARER_CRYSTAL.get() : null;
            case "endless:echo_seal" -> stack.is(Items.ECHO_SHARD) ? FeaturedItems.ECHO_SEAL.get() : null;
            case "endless:archive_fragment" -> stack.is(Items.ARCHER_POTTERY_SHERD) ? FeaturedItems.ARCHIVE_FRAGMENT.get() : null;
            case "endless:crystal_mail" -> stack.is(Items.PAPER) ? FeaturedItems.CRYSTAL_MAIL_BLUEPRINT.get() : null;
            case "endless:hammer_design" -> stack.is(Items.PAPER) ? FeaturedItems.HAMMER_DESIGN_BLUEPRINT.get() : null;
            default -> null;
        };
    }

    static ItemStack upgrade(ServerPlayer player, ItemStack stack) {
        return upgrade(player, stack, true);
    }

    private static ItemStack upgrade(ServerPlayer player, ItemStack stack, boolean owned) {
        if (stack.isEmpty()) return stack;
        stack = upgradeIdentity(player, stack);
        stack = normalizeName(player, stack);
        stack = AdventureLoot.normalizeLegacyLore(player, stack);
        stack = AdventureLoot.normalizeLegacyName(player, stack);
        stack = RolledGear.normalizeWeaponDamage(stack);
        stack = ExpeditionEquipment.migrateWear(stack);
        stack = RolledGear.normalizeAffixLore(player, stack);
        stack = RolledGear.normalizeAffixName(player, stack);
        stack = owned ? LinkedAffixRolls.reconcile(player, stack) : LinkedAffixRolls.prepareShared(player, stack);
        stack = RolledGear.applyAffixLimits(player, stack);
        stack = upgradeContents(player, stack, DataComponents.CONTAINER, owned);
        return upgradeContents(player, stack, DataComponents.BUNDLE_CONTENTS, owned);
    }

    private static <T extends ContainerComponent<T>> ItemStack upgradeContents(ServerPlayer player, ItemStack original,
                                                                              DataComponentType<T> type, boolean owned) {
        var contents = original.get(type);
        if (contents == null || contents.size() == 0) return original;
        var mutable = contents.asMutable();
        var changed = new MutableBoolean();
        mutable.modifySlots(slot -> {
            var before = slot.get();
            var after = upgrade(player, before, owned);
            if (after != before && slot.set(after)) changed.setTrue();
        });
        if (!changed.booleanValue()) return original;
        var result = original.copy();
        result.set(type, mutable.toImmutable());
        return result;
    }

    private static ItemStack upgradeIdentity(ServerPlayer player, ItemStack stack) {
        var custom = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (custom.contains(Research.TOKEN) && !custom.contains(PACK_ITEM)) {
            var replacement = keepsakeReplacement(stack, Research.tokenId(stack));
            if (replacement != null) return stack.transmuteCopy(replacement);
        }
        return stack;
    }

    private static ItemStack normalizeName(ServerPlayer player, ItemStack original) {
        var name = original.get(DataComponents.CUSTOM_NAME);
        if (name == null) return original;
        Component base = name;
        Component inner;
        while ((inner = translatedBase(base)) != null || oldLiteralPrefix(player, original, base)) {
            base = inner != null ? inner : base.getSiblings().getFirst();
        }
        if (base == name) return original;
        var item = original.copy();
        item.remove(DataComponents.CUSTOM_NAME);
        if (!base.equals(GearNames.baseName(item)) && !base.equals(item.getPrototype().get(DataComponents.ITEM_NAME))) {
            item.set(DataComponents.CUSTOM_NAME, base);
        }
        if (name.getStyle().getColor() != null) RolledGear.colorItemName(item, name.getStyle().getColor());
        return item;
    }

    private static Component translatedBase(Component name) {
        if (!(name.getContents() instanceof TranslatableContents text) || !text.getKey().equals("endless.gear.named")
                || text.getArgs().length != 2 || !name.getSiblings().isEmpty()) return null;
        var value = text.getArgs()[1];
        if (value instanceof Component base) return base;
        // Vanilla collapses an unstyled literal component to a string when reading translation arguments.
        return value instanceof String base ? Component.literal(base) : null;
    }

    private static boolean oldLiteralPrefix(ServerPlayer player, ItemStack original, Component name) {
        if (!(name.getContents() instanceof PlainTextContents literal) || !literal.text().endsWith(" · ")
                || name.getSiblings().size() != 1) return false;
        var color = name.getStyle().getColor();
        if (color == null || !name.getStyle().equals(Style.EMPTY.withColor(color).withItalic(false))) return false;
        var base = name.getSiblings().getFirst();
        return RolledGear.isRolled(original)
                || original.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers().stream()
                        .anyMatch(e -> e.modifier().id().getPath().startsWith("reward_affix/"))
                || AdventureLoot.legacyQualityName(player, original, literal.text().substring(0, literal.text().length() - 3),
                        color, base);
    }

    @SubscribeEvent public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            var upgraded = upgrade(player, stack);
            if (upgraded != stack) inventory.setItem(slot, upgraded);
        }
    }

    @SubscribeEvent public static void openContainer(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        for (var slot : event.getContainer().slots) {
            var stack = slot.getItem();
            if (stack.isEmpty() || !slot.mayPlace(stack)) continue;
            var upgraded = upgrade(player, stack, slot.container == player.getInventory());
            if (upgraded != stack) slot.set(upgraded);
        }
    }

    @SubscribeEvent public static void pickUp(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        var entity = event.getItemEntity();
        var stack = entity.getItem();
        var upgraded = upgrade(player, stack);
        if (upgraded != stack) entity.setItem(upgraded);
    }

    private LegacyRewardItems() {}
}
