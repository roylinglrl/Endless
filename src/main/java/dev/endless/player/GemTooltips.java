package dev.endless.player;

import java.util.ArrayList;
import java.util.Collections;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTextTooltip;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class GemTooltips {
    private static final FontDescription SOCKET_FONT = new FontDescription.Resource(
            Identifier.fromNamespaceAndPath("endless", "gem_sockets"));

    // Locate the original contiguous lore before the optional UI mod colors its individual rows.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void addGems(ItemTooltipEvent event) {
        var lines = event.getToolTip();
        if (lines.isEmpty() || event.getDisplay().hideTooltip() || !event.getDisplay().shows(DataComponents.LORE)) return;
        var stack = event.getItemStack();
        var loose = GemSockets.looseEffects(stack);
        if (!loose.isEmpty()) {
            lines.add(1, tier(GemSockets.gemTier(stack)));
            if (loose.getFirst().equals(loose.getLast())) {
                lines.add(2, loose.getFirst().copy().withColor(0xd4cbc0));
            } else {
                lines.add(2, Component.translatable("endless.gem.weapon_effect", loose.getFirst()).withColor(0xd4cbc0));
                lines.add(3, Component.translatable("endless.gem.armor_effect", loose.getLast()).withColor(0xd4cbc0));
            }
            return;
        }
        var sockets = GemSockets.sockets(stack);
        if (sockets.isEmpty()) return;
        var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).styledLines();
        int start = lore.isEmpty() ? -1 : Collections.indexOfSubList(lines, lore);
        int after = start < 0 ? lines.size() : start + lore.size();
        var row = new StringBuilder(sockets.size());
        var effects = new ArrayList<Component>(sockets.size() + 1);
        for (var socket : sockets) {
            var style = socket.gem().map(GemTooltips::appearance).orElse(Appearance.EMPTY);
            row.append(style.icon);
            if (socket.gem().isPresent()) effects.add(socket.effect().copy().withColor(style.color));
        }
        effects.addFirst(Component.literal(row.toString()).withStyle(style -> style.withFont(SOCKET_FONT).withItalic(false).withoutShadow()));
        lines.addAll(after, effects);
        if (!RolledGear.read(stack).contains("weapon_damage")) lines.add(1, tier(RolledGear.tier(stack)));
    }

    private static Component tier(int value) {
        return Component.translatable("endless.gem.tier", value).withColor(0xa3a2a7);
    }

    private enum Appearance {
        EMPTY('\ue100', 0xaaaaaa), RUBY('\ue101', 0xff8b89), SAPPHIRE('\ue102', 0x8ecbff),
        JADE('\ue103', 0x7de2ac), OTHER('\ue104', 0xd4c9ee), PALE('\ue105', 0xe8e6da);

        final char icon;
        final int color;

        Appearance(char icon, int color) { this.icon = icon; this.color = color; }
    }

    private static Appearance appearance(Identifier id) {
        if (!id.getNamespace().equals("endless")) return Appearance.OTHER;
        return switch (id.getPath()) {
            case "ruby" -> Appearance.RUBY;
            case "sapphire" -> Appearance.SAPPHIRE;
            case "jade" -> Appearance.JADE;
            case "pale_gem" -> Appearance.PALE;
            default -> Appearance.OTHER;
        };
    }

    public static boolean socketLine(FormattedCharSequence line) {
        return line.accept((index,style,code) -> code >= 0xe100 && code <= 0xe105 && SOCKET_FONT.equals(style.getFont()));
    }

    /** Keep the text component so the optional UI module can still align the original bitmap glyphs. */
    public static final class SocketRow extends ClientTextTooltip {
        public SocketRow(FormattedCharSequence line) { super(line); }

        @Override public int getHeight(Font font) { return getWidth(font)>0 ? 14 : super.getHeight(font); }

        @Override public void extractText(GuiGraphicsExtractor g, Font font, int x, int y) {
            int width = getWidth(font);
            if (width == 0) return;
            g.fill(x-1,y+2,x+width,y+12,0xff97aaa7);
            super.extractText(g,font,x,y+3);
        }
    }

    private GemTooltips() {}
}
