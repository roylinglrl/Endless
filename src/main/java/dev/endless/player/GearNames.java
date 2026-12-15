package dev.endless.player;

import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;

/** The default item name is synchronized by vanilla. Anvil names always take precedence. */
final class GearNames {
    private static final String FORMAT = "endless.gear.affixed_name";
    private static final Component SPACE = Component.literal(" ");

    private GearNames() {}

    private static TranslatableContents formatted(Component name) {
        return name != null && name.getContents() instanceof TranslatableContents text
                && FORMAT.equals(text.getKey()) && text.getArgs().length == 2 ? text : null;
    }

    static boolean hasPrefixes(ItemStack stack) {
        return formatted(stack.get(DataComponents.ITEM_NAME)) != null;
    }

    // Literal translation arguments can decode as plain strings after a save or network round trip.
    private static Component argument(Object value) {
        return value instanceof Component text ? text : Component.literal(value.toString());
    }

    static Component baseName(ItemStack stack) {
        var formatted = formatted(stack.get(DataComponents.ITEM_NAME));
        return formatted == null ? stack.getItemName() : argument(formatted.getArgs()[1]);
    }

    static void set(ItemStack stack, List<Component> prefixes) {
        if (prefixes.isEmpty() && !hasPrefixes(stack)) return;
        var base = baseName(stack);
        var style = stack.getItemName().getStyle();
        if (style.getColor() != null) base = base.copy().withColor(style.getColor().getValue());
        var name = prefixes.isEmpty() ? base : Component.translatable(FORMAT,
                ComponentUtils.formatList(new LinkedHashSet<>(prefixes), SPACE), base).setStyle(style);
        stack.set(DataComponents.ITEM_NAME, name);
    }

    static void append(ItemStack stack, List<Component> added) {
        if (!added.isEmpty()) stack.set(DataComponents.ITEM_NAME, withPrefixes(stack.getItemName(), added));
    }

    private static Component withPrefixes(Component name, List<Component> added) {
        var existing = formatted(name);
        Component base = existing == null ? name : argument(existing.getArgs()[1]);
        var terms = new LinkedHashSet<Component>();
        if (existing != null) {
            var words = argument(existing.getArgs()[0]);
            if (!words.getSiblings().isEmpty() && words.getContents() == Component.empty().getContents()) {
                for (var word : words.getSiblings()) if (!word.equals(SPACE)) terms.add(word);
            } else {
                terms.add(words);
            }
        }
        if (!terms.addAll(added)) return name;
        var color = name.getStyle().getColor();
        if (existing != null && color != null) base = base.copy().withColor(color.getValue());
        return Component.translatable(FORMAT, ComponentUtils.formatList(terms, SPACE), base).setStyle(name.getStyle());
    }
}
