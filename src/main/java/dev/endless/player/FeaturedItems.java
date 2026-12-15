package dev.endless.player;

import java.util.Collection;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** These reward items enter the creative tab through their configured, playable variants. */
final class FeaturedItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("endless");
    static final DeferredItem<Item> ARCHIVE_FRAGMENT = keepsake("archive_fragment", "archive_fragment");
    static final DeferredItem<Item> WAYFARER_CRYSTAL = keepsake("wayfarer_crystal", "wayfarer_crystal");
    static final DeferredItem<Item> ECHO_SEAL = keepsake("echo_seal", "echo_seal");
    static final DeferredItem<Item> CRYSTAL_MAIL_BLUEPRINT = keepsake("crystal_mail_blueprint", "crystal_mail");
    static final DeferredItem<Item> HAMMER_DESIGN_BLUEPRINT = keepsake("hammer_design_blueprint", "hammer_design");
    static final List<DeferredItem<Item>> GEMS = List.of(gem("pale_gem"));

    private static DeferredItem<Item> gem(String id) {
        return ITEMS.registerItem(id, properties -> new Item(properties) {
            @Override public Component getName(ItemStack stack) {
                var base = super.getName(stack);
                if (stack.hasNonDefault(DataComponents.ITEM_NAME)) return base;
                return GemRules.bundled(stack).name(GemSockets.gemTier(stack), base);
            }
        });
    }

    private static DeferredItem<Item> keepsake(String itemId, String collectionId) {
        var tag = new CompoundTag();
        tag.putString(Research.TOKEN, "endless:" + collectionId);
        return ITEMS.registerSimpleItem(itemId, p -> p.component(DataComponents.CUSTOM_DATA, CustomData.of(tag)));
    }

    static void register(IEventBus bus) { ITEMS.register(bus); }

    static void addMissingCreativeItems(Collection<ItemStack> variants) {
        for (var entry : ITEMS.getEntries()) {
            var item = entry.get();
            if (GEMS.contains(entry)) continue; // Their tiered samples come from the active datapack.
            if (variants.stream().anyMatch(stack -> stack.is(item))) continue;
            variants.add(item.getDefaultInstance());
        }
    }

    private FeaturedItems() {}
}
