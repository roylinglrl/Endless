package dev.endless.client;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/** Only presentation state travels between screens. Actions always come from the current server page. */
abstract class MenuScreen extends Screen {
    record Location(Component title, int page) {}
    record Viewport(int offset, Component focus) {}
    static final class History {
        final LinkedHashMap<Location, Viewport> pages = new LinkedHashMap<>();
        final Map<Component, String> drafts = new HashMap<>();
        CodexScreen.Bookmark book;
    }
    final History history;
    private long clickTime;
    private double clickX, clickY;
    private boolean changedPage;

    MenuScreen(Component title) {
        super(title);
        if (Minecraft.getInstance().gui.screen() instanceof MenuScreen previous) {
            previous.rememberView();
            history = previous.history;
            clickTime = previous.clickTime;
            clickX = previous.clickX;
            clickY = previous.clickY;
            changedPage = true;
        } else history = new History();
    }

    void rememberView() {}
    boolean waiting() { return false; }

    final void closeToGame() {
        if (!waiting()) super.onClose();
    }

    @Override public final boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            if (!event.repeat()) onClose();
            return true;
        }
        if (waiting()) return true;
        if (event.repeat() && event.isSelection() && !(getFocused() instanceof EditBox)) return true;
        if (!(getFocused() instanceof EditBox) && MenuKey.matches(event)) {
            if (!event.repeat()) closeToGame();
            return true;
        }
        return handleKey(event);
    }

    boolean handleKey(KeyEvent event) { return super.keyPressed(event); }

    @Override public final boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (waiting()) return true;
        if (MenuKey.matches(event)) {
            closeToGame();
            return true;
        }
        if (event.isMouse4()) {
            onClose();
            return true;
        }
        if (!event.isLeftMouse()) return handleClick(event, doubleClick);
        // Vanilla's double-click detection stops at a screen change. Don't click through to a new action.
        long now = Util.getMillis();
        boolean repeated = changedPage && now - clickTime < 250
                && Math.abs(clickX - event.x()) < 3 && Math.abs(clickY - event.y()) < 3;
        changedPage = false;
        if (repeated && !isNavigation(event)) return true;
        clickTime = now;
        clickX = event.x();
        clickY = event.y();
        return handleClick(event, doubleClick);
    }

    boolean isNavigation(MouseButtonEvent event) { return false; }
    boolean handleClick(MouseButtonEvent event, boolean doubleClick) { return super.mouseClicked(event, doubleClick); }
    @Override public final boolean isPauseScreen() { return false; }
}
