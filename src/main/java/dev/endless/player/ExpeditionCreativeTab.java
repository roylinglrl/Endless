package dev.endless.player;

import dev.endless.client.CreativeCatalog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = "endless")
public final class ExpeditionCreativeTab {
    public record Variants(List<ItemStack> stacks) implements CustomPacketPayload {
        static final Type<Variants> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless","creative_variants"));
        static final StreamCodec<RegistryFriendlyByteBuf, Variants> CODEC = ItemStack.STREAM_CODEC
                .apply(ByteBufCodecs.list()).map(Variants::new, Variants::stacks);
        @Override public Type<Variants> type() { return TYPE; }
    }

    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "endless");
    private static final TagKey<Item> DISPLAY_ORDER = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("endless", "creative_order"));
    // Read on the logical client by the tab builder. Dedicated servers also build the base tabs.
    private static volatile List<ItemStack> synchronizedItems = List.of();

    public static void setVariants(List<ItemStack> variants) { synchronizedItems = List.copyOf(variants); }

    static void register(IEventBus bus, DeferredRegister.Items items) {
        TABS.register("expedition", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.endless.expedition"))
                .icon(() -> new ItemStack(ArsenalItems.STAFF.get()))
                .displayItems((parameters, output) -> {
                    var entries = ItemStackLinkedSet.createTypeAndComponentsSet();
                    items.getEntries().forEach(item -> entries.add(item.get().getDefaultInstance()));
                    entries.add(dev.endless.world.GemBench.ITEM.get().getDefaultInstance());
                    entries.add(dev.endless.world.ArcaneBench.ITEM.get().getDefaultInstance());
                    synchronizedItems.forEach(stack -> entries.add(stack.copy()));
                    var rank = new HashMap<Item, Integer>();
                    parameters.holders().lookupOrThrow(Registries.ITEM).get(DISPLAY_ORDER).ifPresent(tag ->
                            tag.forEach(holder -> rank.put(holder.value(), rank.size())));
                    entries.removeIf(ArsenalItems::retired);
                    var sorted = new ArrayList<>(entries);
                    // Keep variants of one item together, including unlisted items supplied by a pack.
                    sorted.sort(Comparator.comparingInt((ItemStack stack) -> rank.getOrDefault(stack.getItem(), Integer.MAX_VALUE))
                            .thenComparing(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem())));
                    sorted.forEach(output::accept);
                }).build());
        TABS.register(bus);
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1")
                .playToClient(Variants.TYPE, Variants.CODEC, (data, context) -> CreativeCatalog.update(data.stacks())));
    }

    @SubscribeEvent public static void sync(OnDatapackSyncEvent event) {
        event.getRelevantPlayers().filter(player -> NetworkRegistry.hasChannel(player.connection, Variants.TYPE.id())).forEach(player -> {
            var items = ItemStackLinkedSet.createTypeAndComponentsSet();
            items.addAll(AdventureLoot.creativeVariants(player));
            items.addAll(Research.creativeVariants(player));
            for (var gem : FeaturedItems.GEMS) {
                for (int tier = 1; tier <= 10; tier++) {
                    var sample = GemSockets.withTier(player, gem.get().getDefaultInstance(), tier);
                    if (!sample.isEmpty()) items.add(sample);
                }
            }
            FeaturedItems.addMissingCreativeItems(items);
            PacketDistributor.sendToPlayer(player, new Variants(List.copyOf(items)));
        });
    }

    private ExpeditionCreativeTab() {}
}
