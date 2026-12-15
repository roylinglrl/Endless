package dev.healthdisplay;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

public enum DamageKind {
    TRUE("true_damage", 0xFFFFFF),
    CHAOS("chaos", 0x843DB4),
    POISON("poison", 0x70D85A),
    LIGHTNING("lightning", 0x8489FF),
    FIRE("fire", 0xFF993D),
    MAGIC("magic", 0xD279FF),
    PHYSICAL("physical", 0xFF5555);

    // A type can belong to several tags. In particular NeoForge includes poison in its broader magic tag.
    private static final DamageKind[] PRIORITY = values();
    private final TagKey<DamageType> tag;
    private final int rgb;

    DamageKind(String path, int rgb) {
        this.tag = TagKey.create(Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath("health_display", path));
        this.rgb = rgb;
    }

    public int rgb() { return rgb; }

    public static DamageKind of(DamageSource source) {
        for (DamageKind kind : PRIORITY) {
            if (source.is(kind.tag)) return kind;
        }
        return PHYSICAL;
    }
}
