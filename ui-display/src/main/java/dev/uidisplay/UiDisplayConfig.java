package dev.uidisplay;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class UiDisplayConfig {
    static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue SMOOTH_FONT;
    private static final ModConfigSpec.BooleanValue CENTER_ITEM_TOOLTIPS;
    private static final ModConfigSpec.BooleanValue QUALITY_BORDERS;

    static {
        var config = new ModConfigSpec.Builder();
        SMOOTH_FONT = config.comment("中文使用 Noto Sans SC，英文和数字使用 Google Sans Flex，并关闭文字投影。").define("smoothFont", true);
        CENTER_ITEM_TOOLTIPS = config.comment("将物品提示中的每一行文字居中。").define("centerItemTooltips", true);
        QUALITY_BORDERS = config.comment("按品质绘制物品格与物品提示的边框。").define("qualityBorders", true);
        SPEC = config.build();
    }

    private UiDisplayConfig() {}

    public static boolean smoothFont() { return !SPEC.isLoaded() || SMOOTH_FONT.get(); }
    public static boolean centerItemTooltips() { return !SPEC.isLoaded() || CENTER_ITEM_TOOLTIPS.get(); }
    public static boolean qualityBorders() { return !SPEC.isLoaded() || QUALITY_BORDERS.get(); }
}
