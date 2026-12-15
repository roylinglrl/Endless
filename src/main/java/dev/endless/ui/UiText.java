package dev.endless.ui;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/** Keeps menu text translatable all the way to the receiving player's client. */
public final class UiText {
    private static final Map<String, String> ORIGINALS = bundled("zh_cn");
    private static final Map<String, String> ENGLISH = bundled("en_us");
    private static final Map<String, String> BY_TEXT = reverse(ORIGINALS);

    private UiText() {}

    public static MutableComponent tr(String key, Object... args) {
        return Component.translatable("endless.ui." + key, args);
    }

    public static MutableComponent stageTheme(String id) {
        return Component.translatableWithFallback("endless.ui.campaign." + id, dev.endless.run.Campaign.label(id));
    }

    public static MutableComponent literal(String value) {
        String key = BY_TEXT.get(value);
        return key == null ? authored(value) : Component.translatableWithFallback(key, value);
    }

    /** A pack may change a built-in name, supply its own literal, or reference a translation explicitly. */
    public static MutableComponent data(String key, String value) {
        return isOriginal(key, value) ? Component.translatableWithFallback(key, value) : authored(value);
    }

    public static boolean isOriginal(String key, String value) {
        return value.equals(ORIGINALS.get(key));
    }

    public static String bundledText(String key, java.util.Locale language) {
        return (language.equals(java.util.Locale.ENGLISH) ? ENGLISH : ORIGINALS).get(key);
    }

    public static MutableComponent catalog(String catalog, Identifier id, String suffix, String value) {
        return data(id.getNamespace() + ".data." + catalog + "." + id.getPath().replace('/', '.') + suffix, value);
    }

    public static final class Failure extends IllegalStateException {
        private final Component detail;
        public Failure(String key, Object... args) {
            this(Component.translatable("endless.error." + key,args));
        }
        private Failure(Component detail) {
            super(detail.getString());
            this.detail = detail;
        }
    }

    public static Component message(IllegalStateException failure) {
        return failure instanceof Failure localized ? localized.detail
                : literal(failure.getMessage() == null ? "" : failure.getMessage());
    }

    private static MutableComponent authored(String value) {
        if (value.startsWith("translate:") && value.length() > 10) return Component.translatable(value.substring(10));
        return Component.literal(value);
    }

    public static MutableComponent join(String separator, List<? extends Component> parts) {
        var text = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) text.append(separator);
            text.append(parts.get(i));
        }
        return text;
    }

    private static Map<String,String> bundled(String language) {
        var stream = UiText.class.getResourceAsStream("/assets/endless/lang/" + language + ".json");
        if (stream == null) return Map.of();
        var values = new HashMap<String,String>();
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(e -> values.put(e.getKey(), e.getValue().getAsString()));
        } catch (java.io.IOException | com.google.gson.JsonParseException ex) {
            LogUtils.getLogger().warn("Could not read built-in Endless translations", ex);
        }
        return Map.copyOf(values);
    }

    private static Map<String,String> reverse(Map<String,String> originals) {
        var values = new HashMap<String,String>();
        originals.entrySet().stream().sorted(Map.Entry.comparingByKey()).filter(e -> !e.getValue().isBlank() && !e.getValue().contains("%"))
                .forEach(e -> values.putIfAbsent(e.getValue(),e.getKey()));
        return Map.copyOf(values);
    }
}
