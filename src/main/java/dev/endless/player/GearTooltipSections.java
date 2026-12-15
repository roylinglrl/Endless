package dev.endless.player;

import com.mojang.datafixers.util.Either;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class GearTooltipSections {
    private enum Section { BASE, REGULAR, SPECIAL, UNIQUE }
    private static final List<String> ROMAN_TIERS = List.of("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X");

    public enum Divider implements TooltipComponent, ClientTooltipComponent, FormattedCharSequence {
        INSTANCE;

        public int getWidth(Font font) { return 0; }
        public boolean accept(FormattedCharSink sink) { return true; }
        public int getHeight(Font font) { return 5; }
        public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor graphics) {
            int mid = x+width/2;
            graphics.fill(x,y+2,x+width,y+3,0xff70847f);
            if (width >= 30) {
                graphics.fill(mid-2,y+2,mid+3,y+3,0xffe2bd82);
                graphics.fill(mid,y+1,mid+1,y+4,0xffe2bd82);
            }
        }
    }

    @SubscribeEvent
    public static void register(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(Divider.class, divider -> divider);
    }

    @SubscribeEvent
    public static void group(RenderTooltipEvent.GatherComponents event) {
        var rows = event.getTooltipElements();
        if (!arrange(event.getItemStack(),rows)) return;
        int limit = Math.clamp(event.getScreenWidth()*2/3,218,264);
        if (event.getMaxWidth() > 0 && event.getMaxWidth() <= limit) return;
        var font = Minecraft.getInstance().font;
        int lines = 0;
        for (var row : rows) {
            if (row.left().isPresent() && font.width(row.left().get()) > limit)
                lines += font.split(row.left().get(),limit).size();
            else lines++;
        }
        if (lines*10+20 <= event.getScreenHeight()) event.setMaxWidth(limit);
    }

    // Slot widgets wrap the text before the GUI sees it and bypass GatherComponents.
    public static List<FormattedCharSequence> widgetBody(Minecraft minecraft, ItemStack stack, Component title,
            List<Component> messages, boolean wrap) {
        var rows = new ArrayList<Either<FormattedText, TooltipComponent>>(messages.size() + 1);
        rows.add(Either.left(title));
        for (var message : messages) rows.add(Either.left(message));
        if (!arrange(stack, rows)) return null;
        var body = new ArrayList<FormattedCharSequence>();
        for (int i = 1; i < rows.size(); i++) {
            var text = rows.get(i).left();
            if (text.isEmpty()) body.add(Divider.INSTANCE);
            else if (wrap) body.addAll(Tooltip.splitTooltip(minecraft, (Component) text.get()));
            else body.add(((Component) text.get()).getVisualOrderText());
        }
        return body;
    }

    private static boolean arrange(ItemStack stack, List<Either<FormattedText, TooltipComponent>> rows) {
        if (!RolledGear.isRolled(stack)) return false;
        stack = AffixTooltipPreview.forViewer(stack, Minecraft.getInstance().player);
        var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).styledLines();
        int start = findLore(rows, lore);
        if (start < 0) return false;

        var roll = RolledGear.read(stack);
        var types = roll.getCompoundOrEmpty(RolledGear.AFFIX_SECTIONS);
        var labels = roll.getCompoundOrEmpty(RolledGear.AFFIX_LABELS);
        var groups = new EnumMap<Section, List<Either<FormattedText, TooltipComponent>>>(Section.class);
        var moved = new BitSet();
        int anchor = -1;
        boolean styled = false;
        for (int i = 1; i < rows.size(); i++) {
            if (!(rows.get(i).left().orElse(null) instanceof Component text)) continue;
            Section section = null;
            if (i >= start && i < start + lore.size()) {
                section = switch (types.getStringOr(Integer.toString(i - start), "")) {
                    case "regular" -> Section.REGULAR;
                    case "special" -> Section.SPECIAL;
                    case "unique", "ability" -> Section.UNIQUE;
                    default -> switch (key(text)) {
                        case "endless.gear.attack_damage", "endless.gear.speed", "endless.gear.armor",
                                "endless.gear.reinforced_armor" -> Section.BASE;
                        default -> null;
                    };
                };
                if (section != null && anchor < 0) anchor = i;
            } else if (i < start && (key(text).equals("endless.gear.affix.emberburst")
                    || StormWeapons.unique(stack) && key(text).equals(stack.getItem().getDescriptionId() + ".power"))) {
                section = Section.UNIQUE;
            }
            if (section != null) {
                if (section == Section.SPECIAL || section == Section.UNIQUE) {
                    var label = labels.read(Integer.toString(i - start), net.minecraft.network.chat.ComponentSerialization.CODEC);
                    var detail = text.copy().withColor(ItemUses.POWER_COLOR);
                    if (label.isPresent()) {
                        String name = label.get().getString();
                        String body = text.getString();
                        if (!body.startsWith(name + "：") && !body.startsWith(name + ":"))
                            detail = Component.translatable("endless.gear.named_affix", label.get(), detail).withColor(ItemUses.POWER_COLOR);
                    }
                    rows.set(i, Either.left(detail));
                    styled = true;
                }
                groups.computeIfAbsent(section, ignored -> new ArrayList<>()).add(rows.get(i));
                moved.set(i);
            }
        }
        boolean weapon = roll.contains("weapon_damage") && groups.containsKey(Section.BASE);
        if (anchor < 0 || !weapon && groups.size() < 2) return styled;
        var grouped = new ArrayList<Either<FormattedText, TooltipComponent>>();
        for (var group : groups.values()) {
            if (!grouped.isEmpty()) grouped.add(Either.right(Divider.INSTANCE));
            grouped.addAll(group);
        }
        for (int i = moved.length() - 1; i >= 0; i = moved.previousSetBit(i - 1)) rows.remove(i);
        if (weapon) {
            int tier = Math.clamp(roll.getIntOr("tier", 1), 1, ROMAN_TIERS.size());
            grouped.addFirst(Either.left(Component.literal(" ")));
            grouped.addFirst(Either.left(Component.translatable("endless.gear.weapon_tier", ROMAN_TIERS.get(tier - 1)).withColor(0xb6b4bc)));
            rows.addAll(1, grouped);
        } else {
            rows.addAll(anchor - moved.get(0, anchor).cardinality(), grouped);
        }
        return true;
    }

    // Compare unwrapped lore after color grading and Shift ranges have decorated the visible rows.
    private static int findLore(List<Either<FormattedText, TooltipComponent>> rows, List<Component> lore) {
        if (lore.isEmpty()) return -1;
        for (int start = 1; start + lore.size() <= rows.size(); start++) {
            int i = 0;
            while (i < lore.size() && rows.get(start + i).left().orElse(null) instanceof Component visible) {
                var original = lore.get(i);
                int n = original.getSiblings().size();
                if (!original.getContents().equals(visible.getContents()) || visible.getSiblings().size() < n
                        || !original.getSiblings().equals(visible.getSiblings().subList(0, n))) break;
                i++;
            }
            if (i == lore.size()) return start;
        }
        return -1;
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents translated ? translated.getKey() : "";
    }

    private GearTooltipSections() {}
}
