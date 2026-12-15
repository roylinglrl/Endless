package dev.uidisplay;

import com.google.common.collect.MapMaker;
import java.util.Locale;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

public enum ItemQuality {
    COMMON(0xffbdc5cf), FINE(0xff72d589), RARE(0xff679df5), EPIC(0xffc784fa), UNIQUE(0xffffaa52);

    private static final String GEAR_ROLL = "endless:gear_roll";
    private static final Identifier EMBERBLADE = Identifier.fromNamespaceAndPath("endless", "emberblade");
    // CustomData is immutable. Weak identity keys avoid copying its nested roll template every frame.
    private static final ConcurrentMap<CustomData, String> ROLLED_QUALITIES = new MapMaker().weakKeys().makeMap();
    private final int color;
    private final Identifier slotSprite;

    ItemQuality(int color) {
        this.color = color;
        this.slotSprite = Identifier.fromNamespaceAndPath("ui_display", "slot/" + name().toLowerCase(Locale.ROOT));
    }
    public int color() { return color; }
    public Identifier slotSprite() { return slotSprite; }

    public static ItemQuality of(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null && data.contains(GEAR_ROLL)) {
            String quality = ROLLED_QUALITIES.computeIfAbsent(data, key ->
                    key.copyTag().getCompoundOrEmpty(GEAR_ROLL).getStringOr("quality", ""));
            switch (quality) {
                case "common": return COMMON;
                case "fine": return FINE;
                case "rare": return RARE;
                case "epic": return EPIC;
                case "unique": return UNIQUE;
            }
        }
        if (EMBERBLADE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return UNIQUE;
        return switch (stack.getRarity()) {
            case UNCOMMON -> FINE;
            case RARE -> RARE;
            case EPIC -> EPIC;
            default -> COMMON;
        };
    }
}
