package dev.uidisplay;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.WindowResizeEvent;
import org.jspecify.annotations.Nullable;

@EventBusSubscriber(modid = "ui_display", value = Dist.CLIENT)
public final class ScaledFont {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("ui_display", "smooth");
    private static final Identifier LATIN = Identifier.fromNamespaceAndPath("ui_display", "google_sans_flex.ttf");
    private static final Identifier CHINESE = Identifier.fromNamespaceAndPath("ui_display", "smooth_sans_sc.ttf");
    private static final String SHARED_CHINESE_PUNCTUATION = "¥·‘’“”—‥…";
    private static final FontOption.Filter FILTER = new FontOption.Filter(Map.of(FontOption.UNIFORM, false));
    private static FontSet font;
    private static List<GlyphProvider.Conditional> fallback;
    private static Supplier<Set<FontOption>> options;
    private static final List<GlyphProvider> faces = new ArrayList<>(2);
    private static int density;

    private ScaledFont() {}

    public static List<GlyphProvider.Conditional> attach(FontSet set, List<GlyphProvider.Conditional> providers,
                                                         Supplier<Set<FontOption>> currentOptions) {
        close();
        font = set;
        fallback = providers;
        options = currentOptions;
        return rasterize(Minecraft.getInstance().getWindow().getGuiScale());
    }

    @SubscribeEvent
    public static void onResize(WindowResizeEvent event) {
        int scale = event.getWindow().getGuiScale();
        if (font != null && scale != density) font.reload(rasterize(scale), options.get());
    }

    private static List<GlyphProvider.Conditional> rasterize(int scale) {
        density = Math.max(1, scale);
        closeFaces();
        // The glyph atlas uses nearest sampling. One atlas texel per display pixel preserves
        // the hinted outline and avoids resampling its gray edges or shifting the baseline.
        loadFace(LATIN, ScaledFont::isWestern);
        loadFace(CHINESE, ScaledFont::isCjk);
        var providers = new ArrayList<GlyphProvider.Conditional>(faces.size() + fallback.size());
        for (var face : faces) providers.add(new GlyphProvider.Conditional(face, FILTER));
        providers.addAll(fallback);
        return providers;
    }

    private static void loadFace(Identifier id, IntPredicate characters) {
        var file = new TrueTypeGlyphProviderDefinition(id, 9, density, TrueTypeGlyphProviderDefinition.Shift.NONE, "");
        try {
            var face = file.unpack().left().orElseThrow().load(Minecraft.getInstance().getResourceManager());
            faces.add(new RoutedGlyphs(face, characters));
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Could not read UI Display font {}", id, e);
        }
    }

    private static void closeFaces() {
        faces.forEach(GlyphProvider::close);
        faces.clear();
    }

    public static void close() {
        font = null;
        fallback = null;
        options = null;
        closeFaces();
    }

    private static boolean isWestern(int c) {
        if (c >= 0xff00 && c <= 0xffef || SHARED_CHINESE_PUNCTUATION.indexOf(c) >= 0) return false;
        return c >= 0x20 && c <= 0xff
                || Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN
                || c >= 0x0300 && c <= 0x036f // Combining diacritics
                || c >= 0x2000 && c <= 0x206f // General punctuation
                || c >= 0x20a0 && c <= 0x20cf; // Currency symbols
    }

    private static boolean isCjk(int c) {
        if (SHARED_CHINESE_PUNCTUATION.indexOf(c) >= 0) return true;
        return switch (Character.UnicodeScript.of(c)) {
            case HAN, BOPOMOFO, HIRAGANA, KATAKANA, HANGUL, YI -> true;
            default -> c >= 0x2e80 && c <= 0x303f // CJK radicals, ideographic descriptions and punctuation
                    || c >= 0x3099 && c <= 0x30ff // Shared kana marks
                    || c >= 0x31c0 && c <= 0x33ff // CJK strokes and compatibility forms
                    || c >= 0xfe10 && c <= 0xfe1f // Vertical punctuation
                    || c >= 0xfe30 && c <= 0xfe6f // CJK compatibility and small forms
                    || c >= 0xff00 && c <= 0xffef; // Halfwidth and fullwidth forms
        };
    }

    private static final class RoutedGlyphs implements GlyphProvider {
        private final GlyphProvider delegate;
        private final IntSet supported;

        RoutedGlyphs(GlyphProvider delegate, IntPredicate characters) {
            this.delegate = delegate;
            supported = new IntOpenHashSet(delegate.getSupportedGlyphs());
            supported.removeIf(characters.negate());
        }

        @Override public @Nullable UnbakedGlyph getGlyph(int c) {
            return supported.contains(c) ? delegate.getGlyph(c) : null;
        }

        @Override public IntSet getSupportedGlyphs() {
            return supported;
        }

        @Override public void close() {
            delegate.close();
        }
    }
}
