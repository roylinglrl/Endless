package dev.endless.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Vanilla atlas sprites keep the menus in sync with the player's resource pack. */
final class ExpeditionUi {
    static final int INK = 0xff404040, TEXT = 0xffffffff, DIM = 0xffa0a0a0, ERROR = 0xffa00000;
    private static final Identifier FRAME = Identifier.withDefaultNamespace("recipe_book/overlay_recipe");
    private static final Identifier POPUP = Identifier.withDefaultNamespace("popup/background");
    private static final Identifier SLOT = Identifier.withDefaultNamespace("container/slot");
    private static final Identifier TRACK = Identifier.withDefaultNamespace("widget/scroller_background");
    private static final Identifier THUMB = Identifier.withDefaultNamespace("widget/scroller");

    private ExpeditionUi() {}

    static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.blitSprite(GuiPipeline.TEXTURED,FRAME,x,y,w,h);
    }

    static void popup(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.blitSprite(GuiPipeline.TEXTURED,POPUP,x,y,w,h);
    }

    static void slot(GuiGraphicsExtractor g, int x, int y) {
        g.blitSprite(GuiPipeline.TEXTURED,SLOT,x-1,y-1,18,18);
    }

    static void inset(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill) {
        g.fill(x,y,x+w,y+h,0xff373737);
        g.fill(x+1,y+1,x+w,y+h,0xffffffff);
        g.fill(x+1,y+1,x+w-1,y+h-1,fill);
    }

    static void title(GuiGraphicsExtractor g, Font font, Component label, int left, int right, int y, int color) {
        int w = font.width(label);
        if (w > right-left) {
            g.textRenderer().acceptScrollingWithDefaultCenter(label.copy().withColor(color),left,right,y-9,y+10);
        } else {
            g.text(font,label,(left+right-w)/2,y-font.lineHeight/2,color,false);
        }
    }

    static void navigation(GuiGraphicsExtractor g, int cx, int cy, boolean back, int color) {
        if (back) g.fill(cx-4,cy,cx+5,cy+1,color);
        for (int i = -3; i <= 3; i++) {
            int x = back ? cx-4+Math.abs(i) : cx+i;
            g.fill(x,cy+i,x+1,cy+i+1,color);
            if (!back) g.fill(cx-i,cy+i,cx-i+1,cy+i+1,color);
        }
    }

    /** Use the same range and grab offset for painting, track clicks and drags. */
    static final class Scrollbar {
        private int grab = -1;
        private int x, y, length, thumb, max;

        void layout(int x, int top, int bottom, int visible, int max) {
            this.x = x;
            this.y = top;
            this.max = Math.max(0, max);
            length = Math.max(1, bottom - top);
            thumb = Math.min(length, Math.max(9, length * visible / Math.max(1, visible + this.max)));
            grab = -1;
        }

        private int start(int offset) {
            return y + Math.round((length - thumb) * offset / (float)Math.max(1,max));
        }

        private boolean over(double mx, double my) {
            return max > 0 && mx >= x - 3 && mx < x + 6 && my >= y && my < y + length;
        }

        boolean press(double mx, double my, int offset) {
            if (!over(mx,my)) return false;
            int delta = (int)my - start(offset);
            grab = delta < 0 || delta >= thumb ? thumb/2 : delta;
            return true;
        }

        boolean dragging() { return grab >= 0; }
        void release() { grab = -1; }

        int offset(double my) {
            return Math.clamp(Math.round((my-y-grab)*max/Math.max(1,length-thumb)),0,max);
        }

        void draw(GuiGraphicsExtractor g, int offset) {
            if (max <= 0) return;
            int pos = start(offset);
            g.blitSprite(GuiPipeline.TEXTURED,TRACK,x-1,y,6,length);
            g.blitSprite(GuiPipeline.TEXTURED,THUMB,x-1,pos,6,thumb);
            if (dragging() || over(g.mouseX(),g.mouseY())) g.fill(x-1,pos,x+5,pos+thumb,0x40ffffff);
        }
    }
}
