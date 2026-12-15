package dev.healthdisplay;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class HealthDisplayConfig {
    private static final ModConfigSpec SPEC;
    private static final double DEFAULT_DISTANCE = 32;
    private static final ModConfigSpec.DoubleValue MAX_DISTANCE;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("target");
        MAX_DISTANCE = builder.comment("Maximum distance in blocks for the target health bar.")
                .translation("health_display.configuration.maxDistance")
                .defineInRange("maxDistance", DEFAULT_DISTANCE, 1.0, 256.0);
        builder.pop();
        SPEC = builder.build();
    }

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC);
    }

    public static double maxDistance() {
        return SPEC.isLoaded() ? MAX_DISTANCE.getAsDouble() : DEFAULT_DISTANCE;
    }

    private HealthDisplayConfig() {}
}
