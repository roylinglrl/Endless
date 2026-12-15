package dev.endless.player;

import dev.endless.ui.UiText;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@EventBusSubscriber(modid = "endless")
public final class ItemUses {
    static final int POWER_COLOR = 0xff982e;
    private static final String PREFIX = "endless.item_use.";
    private static final String PASSIVE = PREFIX + "passive";
    private static final Identifier RUNE = Identifier.fromNamespaceAndPath("endless", "tempering_rune");
    private static volatile Catalog clientCatalog;

    private record Catalog(Map<Identifier, Component> texts) implements CustomPacketPayload {
        private static final Type<Catalog> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless", "item_uses"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Catalog> CODEC =
                ByteBufCodecs.<RegistryFriendlyByteBuf, Identifier, Component, Map<Identifier, Component>>map(
                        HashMap::new, Identifier.STREAM_CODEC, ComponentSerialization.STREAM_CODEC).map(Catalog::new, Catalog::texts);
        private Catalog { texts = Map.copyOf(texts); }
        @Override public Type<Catalog> type() { return TYPE; }
    }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").optional()
                .playToClient(Catalog.TYPE, Catalog.CODEC, (packet, context) -> clientCatalog = packet));
    }
    public static void disconnect() { clientCatalog = null; }

    @SubscribeEvent public static void sync(OnDatapackSyncEvent event) {
        var players = event.getRelevantPlayers().filter(p -> NetworkRegistry.hasChannel(p.connection, Catalog.TYPE.id())).toList();
        if (players.isEmpty()) return;
        var catalog = catalog(players.getFirst());
        for (var player : players) PacketDistributor.sendToPlayer(player, catalog);
    }

    private static Catalog catalog(ServerPlayer player) {
        Map<Identifier, Component> texts = new HashMap<>();
        for (var relic : RunRelics.catalog(player)) texts.put(relic.id().withPrefix("relic/"), relic.effectText());
        Arcana.scrollDescriptions(player).forEach((id, use) -> texts.put(id.withPrefix("spell/"), use));
        Research.entries(player).forEach((id, entry) -> {
            if (entry.blueprint()) texts.put(id.withPrefix("blueprint/"), UiText.catalog("research", id, "", entry.name()));
        });
        var recipes = Smithing.recipes(player).stream().filter(recipe -> recipe.material().equals(RUNE) && recipe.count() > 0)
                .map(recipe -> recipe.action().equals("socket") ? Component.translatable(PREFIX + "socket")
                        : UiText.literal(recipe.name())).distinct().toList();
        if (!recipes.isEmpty()) {
            var actions = Component.empty();
            for (var recipe : recipes) {
                if (!actions.getSiblings().isEmpty()) actions.append(Component.translatable("endless.codex.separator"));
                actions.append(recipe);
            }
            texts.put(RUNE, Component.translatable(PREFIX + "smith", actions));
        }
        return new Catalog(texts);
    }

    static void describeRelicIcon(ItemStack icon, Component effect) {
        var line = Component.translatable(PASSIVE, effect).withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY));
        icon.set(DataComponents.LORE, new ItemLore(List.of(line)));
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        if (event.getToolTip().isEmpty() || event.getDisplay().hideTooltip() || !event.getDisplay().shows(DataComponents.LORE)) return;
        var stack = event.getItemStack();
        // A preview can use any physical item as its icon. Its lore describes the frozen reward.
        var lore = stack.get(DataComponents.LORE);
        if (lore != null && lore.lines().stream().anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                && contents.getKey().equals(PASSIVE))) return;
        var catalog = clientCatalog;
        var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (stack.getItem() instanceof RelicItems) {
            var effect = catalog == null ? null : catalog.texts().get(item.withPrefix("relic/"));
            var role = catalog != null && effect == null ? "unavailable" : "relic";
            event.getToolTip().add(1, Component.translatable(PREFIX + role).withStyle(ChatFormatting.GRAY));
            if (effect != null) event.getToolTip().add(2, effect.copy().withStyle(ChatFormatting.GRAY));
            return;
        }
        if (StormWeapons.themed(stack) || StormWeapons.charm(stack) || stack.is(ArsenalItems.RIFT_BOW.get())
                || stack.is(ArsenalItems.STORM_WAND.get()) || stack.is(ArsenalItems.ARC_BLADE.get())) {
            if (!RolledGear.isRolled(stack) && !ExpeditionKit.isStartingItem(stack)) {
                if (StormWeapons.unique(stack)) event.getToolTip().set(0,event.getToolTip().getFirst().copy().withColor(0xff982e));
                else if (RolledGear.quality(stack).equals("fine")) event.getToolTip().set(0,event.getToolTip().getFirst().copy().withStyle(ChatFormatting.GREEN));
            }
            boolean describedByAffix = stack.is(ArsenalItems.STORM_PIKE.get()) && RolledGear.stat(stack,"stormforge") > 0
                    || stack.is(ArsenalItems.RIFT_BOW.get()) && RolledGear.stat(stack,"rift_shot") > 0;
            if (!stack.is(ArsenalItems.THUNDERSPINE.get()) && !describedByAffix) {
                String key = stack.getItem().getDescriptionId();
                var description = Component.translatable(key + ".codex");
                if (StormWeapons.unique(stack)) description = Component.translatable(key + ".power", description);
                boolean unique = StormWeapons.unique(stack) || stack.is(ArsenalItems.STORM_PIKE.get()) || stack.is(ArsenalItems.RIFT_BOW.get());
                event.getToolTip().add(1, description.withColor(unique ? POWER_COLOR : StormWeapons.COLOR));
            }
            return;
        }
        var role = use(stack, item, catalog);
        if (role != null) event.getToolTip().add(1, role.copy().withStyle(ChatFormatting.GRAY));
    }

    private static Component use(ItemStack stack, Identifier item, Catalog catalog) {
        String token = Research.tokenId(stack);
        if (!token.isEmpty()) {
            var id = Identifier.tryParse(token);
            var project = id == null || catalog == null ? null : catalog.texts().get(id.withPrefix("blueprint/"));
            return project == null ? Component.translatable(PREFIX + "keepsake")
                    : Component.translatable(PREFIX + "blueprint", project);
        }
        if (!item.getNamespace().equals("endless")) return null;
        return switch (item.getPath()) {
            case "trail_sword", "forester_axe", "scout_bow", "dagger", "greatsword", "spear", "warhammer",
                    "hand_cannon", "returning_blade", "runic_staff", "arcane_staff" ->
                    Component.translatable(stack.getItem().getDescriptionId() + ".codex");
            case "scroll_lightning", "scroll_spark", "scroll_fireball", "scroll_radiance", "scroll_vines", "scroll_stone", "scroll_dash" -> {
                var marker = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
                var key = marker.contains("endless:spell") ? marker.copyTag().getStringOr("endless:spell", "") : "";
                var spell = key.isEmpty() ? item.withPath(item.getPath().substring("scroll_".length())) : Identifier.tryParse(key);
                var use = spell == null || catalog == null ? null : catalog.texts().get(spell.withPrefix("spell/"));
                yield use != null ? use
                        : Component.translatable(PREFIX + (catalog == null ? "scroll" : "unavailable"));
            }
            case "tempering_rune" -> catalog == null ? Component.translatable("item.endless.tempering_rune.codex")
                    : catalog.texts().getOrDefault(RUNE, Component.translatable(PREFIX + "no_smith_recipe"));
            default -> null;
        };
    }

    private ItemUses() {}
}
