package dev.endless.player;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** The innate slot is derived from the item and is never stored as a removable inscription. */
public final class StaffSpells {
    private static final String WRITTEN = "endless:inscriptions";
    private static final String SELECTED = "endless:selected_spell";
    public enum Target { FREE, ENEMY, SELF, ALLY_OR_SELF, ANY }
    public enum Skill {
        SPARK(Target.FREE), FIREBALL(Target.FREE), RADIANCE(Target.ENEMY),
        VINES(Target.FREE), STONE(Target.SELF), DASH(Target.ALLY_OR_SELF), LIGHTNING(Target.ENEMY);

        public final Target target;
        public final String key;
        public final Identifier id, icon;
        Skill(Target target) {
            this.target = target;
            key = name().toLowerCase(java.util.Locale.ROOT);
            id = Identifier.parse("endless:" + key);
            icon = Identifier.parse("endless:spell/" + key);
        }
        public Component title() { return Component.translatable("endless.spell." + key); }
        static Skill find(String key) {
            for (var skill : values()) if (skill.key.equals(key)) return skill;
            return null;
        }
    }
    private StaffSpells() {}

    public static int capacity(ItemStack stack) {
        if (stack.is(ArsenalItems.ARCANE_STAFF.get())) return 3;
        return stack.is(ArsenalItems.STAFF.get()) || stack.is(ArsenalItems.STORM_WAND.get()) ? 5 : 0;
    }
    public static Skill scroll(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!item.getNamespace().equals("endless") || !item.getPath().startsWith("scroll_")) return null;
        var skill = Skill.find(item.getPath().substring(7));
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (skill != null && data != null && data.contains("endless:spell")) {
            var id = Identifier.tryParse(data.copyTag().getStringOr("endless:spell",""));
            return id != null && id.getNamespace().equals("endless") ? Skill.find(id.getPath()) : null;
        }
        return skill;
    }
    public static List<Skill> list(ItemStack staff) {
        int limit = capacity(staff);
        if (limit == 0) return List.of();
        var skills = new ArrayList<Skill>(limit);
        skills.add(staff.is(ArsenalItems.STORM_WAND.get()) ? Skill.RADIANCE : Skill.SPARK);
        var tag = staff.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (tag.contains(WRITTEN)) {
            for (String key : tag.copyTag().getStringOr(WRITTEN, "").split(",")) {
                Skill skill = Skill.find(key);
                if (skill != null && !skills.contains(skill)) skills.add(skill);
                if (skills.size() == limit) break;
            }
        }
        return skills;
    }
    public static Skill selected(ItemStack stack) {
        if (capacity(stack) == 0) return scroll(stack);
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (!data.contains(SELECTED)) return stack.is(ArsenalItems.STORM_WAND.get()) ? Skill.RADIANCE : Skill.SPARK;
        var skill = Skill.find(data.copyTag().getStringOr(SELECTED,""));
        var skills = list(stack);
        return skills.contains(skill) ? skill : skills.getFirst();
    }
    public static void cycle(ItemStack staff, int delta) {
        var skills = list(staff);
        if (skills.size() < 2 || (delta != 1 && delta != -1)) return;
        var next = skills.get(Math.floorMod(skills.indexOf(selected(staff)) + delta, skills.size()));
        CustomData.update(DataComponents.CUSTOM_DATA, staff, t -> {
            if (next == skills.getFirst()) t.remove(SELECTED);
            else t.putString(SELECTED, next.key);
        });
    }
    public static boolean canWrite(ItemStack staff, ItemStack scroll) {
        var skill = scroll(scroll);
        var skills = list(staff);
        return skill != null && skills.size() < capacity(staff) && !skills.contains(skill);
    }
    public static boolean write(ItemStack staff, ItemStack scroll) {
        if (!canWrite(staff, scroll)) return false;
        var skills = list(staff);
        skills.add(scroll(scroll));
        save(staff, skills, selected(staff));
        scroll.shrink(1);
        return true;
    }
    public static boolean erase(ItemStack staff, Skill skill) {
        var skills = list(staff);
        if (skills.indexOf(skill) <= 0) return false;
        skills.remove(skill);
        save(staff, skills, selected(staff));
        return true;
    }
    static void restore(ItemStack original, ItemStack result) {
        if (capacity(original) > 0 && result.is(original.getItem()))
            save(result, list(original), selected(original));
    }
    private static void save(ItemStack staff, List<Skill> skills, Skill active) {
        CustomData.update(DataComponents.CUSTOM_DATA, staff, t -> {
            if (skills.size() == 1) t.remove(WRITTEN);
            else t.putString(WRITTEN, String.join(",", skills.stream().skip(1).map(s -> s.key).toList()));
            if (active == skills.getFirst() || !skills.contains(active)) t.remove(SELECTED);
            else t.putString(SELECTED, active.key);
        });
    }
}
