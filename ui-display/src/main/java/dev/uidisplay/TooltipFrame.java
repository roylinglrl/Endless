package dev.uidisplay;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;

public final class TooltipFrame {
    private TooltipFrame() {}

    public static void draw(GuiGraphicsExtractor graphics, int x, int y, int width, int height, ItemQuality quality) {
        int left = x - 3;
        int right = x + width + 2;
        int top = y - 3;
        int bottom = y + height + 2;
        // Tint only the interior; resource-pack and vanilla outer frames stay intact.
        int color = quality.color();
        int tint = (ARGB.scaleRGB(color,0.25F) & 0x00ffffff) | 0x72000000;
        graphics.fillGradient(left+1,top+1,right,bottom,tint,0xa4101b20);
        int rim = ARGB.scaleRGB(color, quality == ItemQuality.COMMON ? 0.58F : 0.87F);
        int shade = ARGB.scaleRGB(rim, 0.53F);
        graphics.fill(left + 1, top, right, top + 1, rim);
        graphics.fillGradient(left, top + 1, left + 1, bottom, rim, shade);
        graphics.fillGradient(right, top + 1, right + 1, bottom, rim, shade);
        graphics.fill(left + 1, bottom, right, bottom + 1, shade);
        if (quality == ItemQuality.COMMON) return;

        int glint = ARGB.linearLerp(0.34F, color, 0xffffffff);
        int length = Math.min(quality == ItemQuality.FINE ? 3 : 6, (right-left-1)/2);
        graphics.fill(left + 1, top, left + 1 + length, top + 1, glint);
        graphics.fill(right - length, top, right, top + 1, glint);
        if (quality == ItemQuality.FINE) return;

        // Corner inlays occupy the padding and leave icons and glyphs unobstructed.
        for (int side : new int[] {left + 1, right - 1}) {
            graphics.fill(side, top + 1, side + 1, top + 3, glint);
            graphics.fill(side, bottom - 2, side + 1, bottom, rim);
        }
        if (quality == ItemQuality.RARE || width < 12) return;

        int middle = (left + right) / 2;
        gem(graphics, middle, top, rim, glint);
        if (quality == ItemQuality.UNIQUE) {
            gem(graphics, middle, bottom, rim, glint);
            for (int side : new int[] {middle - 5, middle + 5}) {
                graphics.fill(side, top - 1, side + 1, top, glint);
                graphics.fill(side, bottom + 1, side + 1, bottom + 2, glint);
            }
        }
    }

    private static void gem(GuiGraphicsExtractor graphics, int x, int y, int color, int glint) {
        graphics.fill(x - 2, y, x + 3, y + 1, color);
        graphics.fill(x - 1, y - 1, x + 2, y + 2, color);
        graphics.fill(x, y - 2, x + 1, y + 3, color);
        graphics.fill(x, y - 1, x + 1, y + 1, glint);
    }
}
