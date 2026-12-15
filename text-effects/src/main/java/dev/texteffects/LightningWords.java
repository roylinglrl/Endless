package dev.texteffects;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.util.StringDecomposer;

public final class LightningWords {
    private static final String ENGLISH = "chain lightning";
    private static final int GOLD = 0xffca32;
    private static final TextColor[] MARKERS = new TextColor[ENGLISH.length()];
    static {
        for (int i = 0; i < MARKERS.length; i++) MARKERS[i] = TextColor.fromRgb(GOLD + i);
    }

    private LightningWords() {}

    // Marker identity is local to rendering. An authored color with the same RGB stays ordinary text.
    public static int phase(Style style) {
        TextColor color = style.getColor();
        if (color == null) return -1;
        int i = color.getValue() - GOLD;
        return i >= 0 && i < MARKERS.length && MARKERS[i] == color ? i : -1;
    }

    public static int animatedColor(int phase, long millis) {
        // One short glint crosses the word, followed by a longer interval of steady gold.
        double distance = Math.abs((millis % 1800) / 39.0 - 2 - phase);
        double intensity = Math.max(0, 1 - distance / 1.6);
        return 0xff0000 | (202 + (int)(50 * intensity)) << 8 | (50 + (int)(155 * intensity));
    }

    public static boolean emit(FormattedCharSequence input, FormattedCharSink output) {
        var matcher = new Matcher(output);
        return input.accept(matcher) && matcher.flush(false);
    }

    public static FormattedText beforeWrap(FormattedText input, Style initialStyle) {
        String text = input.getString(FormattedText.DEFAULT_MAX_ITERATION);
        if (text.indexOf('§') >= 0) text = ChatFormatting.stripFormatting(text);
        if (!text.contains("连锁闪电") && !text.contains("連鎖閃電") && !containsEnglish(text)) return input;
        var runs = new StyledRuns();
        emit(sink -> StringDecomposer.iterateFormatted(input, initialStyle, sink), runs);
        return runs.finish();
    }

    private static boolean containsEnglish(String text) {
        return (text.indexOf('C') >= 0 || text.indexOf('c') >= 0) && text.toLowerCase(Locale.ROOT).contains(ENGLISH);
    }

    private static final class Matcher implements FormattedCharSink {
        private final FormattedCharSink out;
        private String word;
        private int count;
        private int[] indices;
        private int[] letters;
        private Style[] styles;

        Matcher(FormattedCharSink out) { this.out = out; }

        @Override public boolean accept(int index, Style style, int cp) {
            int lower = cp >= 'A' && cp <= 'Z' ? cp + 32 : cp;
            if (count > 0 && lower != word.charAt(count) && !flush(false)) return false;
            if (count == 0) {
                word = switch (lower) {
                    case '连' -> "连锁闪电";
                    case '連' -> "連鎖閃電";
                    case 'c' -> ENGLISH;
                    default -> null;
                };
                if (word == null) return out.accept(index, style, cp);
                if (indices == null) {
                    indices = new int[MARKERS.length];
                    letters = new int[MARKERS.length];
                    styles = new Style[MARKERS.length];
                }
            }
            indices[count] = index;
            styles[count] = style;
            letters[count++] = cp;
            return count < word.length() || flush(true);
        }

        boolean flush(boolean matched) {
            for (int i = 0; i < count; i++) {
                Style style = styles[i];
                if (matched) style = style.withColor((TextColor)null).withColor(MARKERS[i]);
                if (!out.accept(indices[i], style, letters[i])) return false;
            }
            count = 0;
            return true;
        }
    }

    private static final class StyledRuns implements FormattedCharSink {
        final List<FormattedText> parts = new ArrayList<>();
        final StringBuilder buffer = new StringBuilder();
        Style current = Style.EMPTY;

        @Override public boolean accept(int index, Style style, int cp) {
            if (current != style) { finishRun(); current = style; }
            buffer.appendCodePoint(cp);
            return true;
        }
        private void finishRun() {
            if (!buffer.isEmpty()) {
                parts.add(FormattedText.of(buffer.toString(), current));
                buffer.setLength(0);
            }
        }
        FormattedText finish() { finishRun(); return FormattedText.composite(parts); }
    }
}
