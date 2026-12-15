package dev.combatoverhaul;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public enum WeaponFamily {
    DAGGER("daggers", -.55), GREATSWORD("greatswords", .4), HAMMER("hammers", 0),
    POLEARM("polearms", 1.65), AXE("axes", 0), SWORD("swords", 0);

    private static final WeaponFamily[] ORDERED = values();
    private final TagKey<Item> tag;
    final double reachBonus;

    WeaponFamily(String path, double reachBonus) {
        tag = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("combat_overhaul", path));
        this.reachBonus = reachBonus;
    }

    public static WeaponFamily of(ItemStack stack) {
        for (var family : ORDERED) if (stack.is(family.tag)) return family;
        return null;
    }
}
