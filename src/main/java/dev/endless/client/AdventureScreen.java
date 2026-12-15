package dev.endless.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.endless.ui.AdventureDialogs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

public final class AdventureScreen extends MenuScreen {
    private record Row(ItemStack icon, List<FormattedCharSequence> text, int y) {}
    private record Positioned(AbstractWidget widget, int offset) {}
    private enum Face { ITEM, TEXT, LOBBY, PRIMARY, BACK, CLOSE }

    private final AdventureDialogs.View page;
    private final Location location;
    private boolean goingBack;
    private int pagerTop;
    private final List<Row> rows = new ArrayList<>();
    private final List<Positioned> controls = new ArrayList<>();
    private final List<DialogButton> header = new ArrayList<>();
    private final List<AbstractWidget> footer = new ArrayList<>();
    private List<FormattedCharSequence> seedLines = List.of();
    private EditBox seed;
    private EditBox focusedSeed;
    private String seedDraft;
    private int left, top, panelWidth, panelHeight, bodyTop, bodyEnd, contentHeight, seedLabelY, scroll;
    private int backIndex;
    private int summaryWidth, lobbyDivider, footerTop;
    private final ExpeditionUi.Scrollbar bar = new ExpeditionUi.Scrollbar();
    private boolean submitted;

    private AdventureScreen(AdventureDialogs.View page, AdventureScreen previous) {
        super(page.title());
        this.page = page;
        location = new Location(page.title(), page.pager().current());
        seedDraft = history.drafts.getOrDefault(page.inputLabel(), "");
        if (previous != null && page.refreshOf() == previous.page.id() && previous.seed != null
                && previous.getFocused() == previous.seed && page.inputLabel().equals(previous.page.inputLabel())) {
            focusedSeed = previous.seed;
        }
        var saved = history.pages.get(location);
        if (saved != null) scroll = saved.offset();
    }

    @Override void rememberView() {
        if (seed != null) history.drafts.put(page.inputLabel(), currentDraft());
        Component focus = getFocused() instanceof AbstractWidget widget ? widget.getMessage() : null;
        history.pages.putLast(location, new Viewport(scroll, focus));
        if (history.pages.size() > 32) history.pages.pollFirstEntry();
    }

    public static void open(AdventureDialogs.View page) {
        var client = Minecraft.getInstance();
        var previous = client.gui.screen() instanceof AdventureScreen current ? current : null;
        if (page.refreshOf() != 0 && (previous == null || previous.page.id() != page.refreshOf())) {
            // A roster update may arrive after the player closed the hall.
            ClientPacketDistributor.sendToServer(new AdventureDialogs.Choice(page.id(), -1, ""));
            return;
        }
        var next = new AdventureScreen(page, previous);
        client.gui.setScreen(next);
        if (page.refreshOf() != 0 && previous.goingBack && client.gui.screen() == next) next.onClose();
    }

    private String currentDraft() { return seed == null ? seedDraft : seed.getValue(); }

    @Override protected void setInitialFocus() {
        if (seed != null && seed == focusedSeed) {
            setFocused(seed);
            focusedSeed = null;
            return;
        }
        var saved = history.pages.get(location);
        if (saved != null && saved.focus() != null && minecraft.getLastInputType().isKeyboard()) {
            for (var child : children()) {
                if (child instanceof AbstractWidget widget && widget.active && widget.getMessage().equals(saved.focus())) {
                    setInitialFocus(widget);
                    return;
                }
            }
        }
        super.setInitialFocus();
    }

    public static void dismiss(long id) {
        var client = Minecraft.getInstance();
        if (client.gui.screen() instanceof AdventureScreen screen && screen.page.id() == id) client.gui.setScreen(null);
        else if (client.gui.screen() instanceof TalentTreeScreen screen) screen.dismiss(id);
        else CodexScreen.dismiss(id);
    }

    @Override protected void init() {
        if (page.lobby() && seed != null && seed.isFocused()) focusedSeed = seed;
        seedDraft = currentDraft();
        seed = null;
        rows.clear();
        header.clear();
        footer.clear();
        controls.clear();
        var entries = new ArrayList<Integer>();
        backIndex = -1;
        int pager = page.pager().index();
        for (int i = 0; i < page.buttons().size(); i++) {
            if (pager >= 0 && (i == pager || i == pager + 1)) continue;
            if (page.buttons().get(i).returnsToParent() && backIndex < 0) backIndex = i;
            else entries.add(i);
        }
        if (page.lobby()) {
            initLobby(entries);
            finishLayout();
            return;
        }
        boolean iconMenu = !page.labeledIcons() && !entries.isEmpty() && entries.stream().allMatch(i -> !page.buttons().get(i).icon().isEmpty());
        panelWidth = Math.min(iconMenu ? 266 : 352, width - 12);
        left = (width - panelWidth) / 2;
        int inner = panelWidth - 28;
        int y = 0;
        boolean[] linked = new boolean[page.lines().size()];
        for (var action : page.buttons()) {
            if (action.previewRow() >= 0 && action.previewRow() < linked.length) linked[action.previewRow()] = true;
        }
        for (int i = 0; i < page.lines().size(); i++) {
            if (linked[i]) continue;
            var line = page.lines().get(i);
            boolean icon = !line.icon().isEmpty();
            var text = font.split(line.caption(), Math.max(10, inner - (icon ? 38 : 16)));
            rows.add(new Row(line.icon(), text, y));
            y += Math.max(icon ? 16 : 0, text.size() * 11) + 11;
        }
        if (!rows.isEmpty()) y += 1;
        seedLines = font.split(page.inputLabel(), Math.max(10, inner));
        if (!page.inputLabel().getString().isEmpty()) {
            seedLabelY = y;
            seed = new EditBox(font, left + 14, 0, inner, 18, page.inputLabel());
            seed.setMaxLength(20);
            seed.setValue(seedDraft);
            int labelHeight = seedLines.size() * 11;
            place(seed, y + labelHeight + 2);
            y += labelHeight + 27;
        }

        for (var it = entries.iterator(); it.hasNext();) {
            int index = it.next();
            if (!page.buttons().get(index).prominent()) continue;
            place(lobbyButton(index,left+14,0,inner,22,Face.PRIMARY),y);
            y += 26;
            it.remove();
        }
        for (int first = 0; first < entries.size();) {
            boolean tiles = !page.labeledIcons() && !page.buttons().get(entries.get(first)).icon().isEmpty();
            int end = first + 1;
            while (end < entries.size() && (page.labeledIcons() || tiles == !page.buttons().get(entries.get(end)).icon().isEmpty())) end++;
            int columns = inner < 216 || page.buttons().get(entries.get(first)).previewRow() >= 0 ? 1 : 2;
            int half = (inner-4)/2;
            if (!tiles && columns == 2) {
                int clipped = 0;
                for (int i=first; i<end; i++) {
                    var a = page.buttons().get(entries.get(i));
                    if (font.width(a.label()) > half - (a.icon().isEmpty() && preview(a).isEmpty() ? 14 : 34)) clipped++;
                }
                if (clipped * 2 >= end-first) columns = 1;
            }
            if (tiles) {
                int capacity = Math.clamp((inner + 4) / 46, 1, 5);
                int count = end - first;
                columns = Math.ceilDiv(count, Math.ceilDiv(count, capacity));
            }
            int cellWidth = tiles ? Math.min(42, inner) : (inner - 4 * (columns - 1)) / columns;
            int cellHeight = tiles ? 26 : 20;
            for (int row = first; row < end; row += columns) {
                int count = Math.min(columns, end - row);
                int x = tiles ? (width - count * cellWidth - (count - 1) * 4) / 2 : left + 14;
                for (int col = 0; col < count; col++) {
                    int index = entries.get(row + col);
                    var action = page.buttons().get(index);
                    ItemStack icon = action.icon().isEmpty() ? preview(action) : action.icon();
                    int w = !tiles && count == 1 ? inner : cellWidth;
                    var button = new DialogButton(x + col * (cellWidth + 4), 0, w, cellHeight, action.label(),
                            tiles ? Face.ITEM : Face.TEXT, icon, () -> choose(index));
                    button.active = action.enabled();
                    if (!action.hint().getString().isEmpty() || tiles || (page.labeledIcons() || icon.isEmpty()) && font.width(action.label()) > w - (icon.isEmpty() ? 14 : 34)) {
                        Component hint = action.hint().getString().isEmpty() ? action.label()
                                : action.label().copy().append("\n").append(action.hint());
                        button.setTooltip(Tooltip.create(hint));
                    }
                    place(button, y);
                }
                y += cellHeight + 4;
            }
            first = end;
        }
        contentHeight = Math.max(0, y - 4);
        int pagedHeight = seed != null ? 200 : iconMenu ? 154 : 168;
        panelHeight = Math.min(height - 10, pager < 0 ? Math.max(57, 42 + contentHeight) : pagedHeight);
        top = (height - panelHeight) / 2;
        bodyTop = top + 31;
        bodyEnd = top + panelHeight - (pager < 0 ? 9 : 34);
        finishLayout();
    }

    private void finishLayout() {
        var pager = page.pager();
        if (pager.index() >= 0) {
            pagerTop = top + panelHeight - 28;
            pageControl(pager.index(), left + 12);
            pageControl(pager.index() + 1, left + panelWidth - 84);
        }
        bar.layout(left+panelWidth-12,bodyTop,bodyEnd,bodyEnd-bodyTop,maxScroll());
        applyScroll(scroll);

        if (backIndex >= 0) {
            var label = page.buttons().get(backIndex).label();
            addHeader(left + 9, label, Face.BACK, () -> choose(backIndex));
        }
        addHeader(left + panelWidth - 29, Component.translatable("ui.endless.close"), Face.CLOSE, this::closeToGame);
    }

    private void pageControl(int index, int x) {
        var action = page.buttons().get(index);
        var button = new DialogButton(x, pagerTop, 72, 20, action.label(), Face.TEXT, ItemStack.EMPTY, () -> choose(index));
        button.active = action.enabled() && !submitted;
        footer.add(addWidget(button));
    }

    private void initLobby(List<Integer> entries) {
        panelWidth = Math.min(462, width - 12);
        left = (width - panelWidth) / 2;
        int inner = panelWidth - 27;
        boolean split = inner >= 272 && !page.lines().isEmpty() && !entries.isEmpty();
        summaryWidth = split ? Math.min(162, inner * 38 / 100) : inner;
        lobbyDivider = split ? left + 12 + summaryWidth + 5 : 0;
        int rowHeight = 0;
        for (var line : page.lines()) {
            var text = font.split(line.caption(), Math.max(10, summaryWidth - (line.icon().isEmpty() ? 14 : 36)));
            rows.add(new Row(line.icon(), text, rowHeight));
            rowHeight += Math.max(16, text.size() * 11) + 11;
        }
        int actionLeft = split ? lobbyDivider + 7 : left + 12;
        int actionWidth = left + panelWidth - 15 - actionLeft;
        int primary = entries.stream().filter(i -> page.buttons().get(i).prominent()).findFirst().orElse(-1);
        int secondary = entries.size() - (primary < 0 ? 0 : 1);
        int columns = actionWidth >= 229 && secondary > 1 ? 2 : 1;
        int gap = 5;
        int stride = 20+gap;
        int cellWidth = (actionWidth - gap * (columns - 1)) / columns;
        int actionsTop = split || rows.isEmpty() ? 0 : rowHeight + 4;
        int count = 0;
        for (int index : entries) {
            if (index == primary) continue;
            int x = actionLeft + (count % columns) * (cellWidth + gap);
            int y = actionsTop + (count / columns) * stride;
            int w = count == secondary-1 && count % columns == 0 ? actionWidth : cellWidth;
            place(lobbyButton(index,x,0,w,stride-gap,Face.LOBBY),y);
            count++;
        }
        contentHeight = Math.max(rowHeight,actionsTop+Math.ceilDiv(count,columns)*stride)-3;
        boolean hasSeed = !page.inputLabel().getString().isEmpty();
        int footerHeight = primary >= 0 || hasSeed ? (hasSeed ? 47 : 38) : 0;
        panelHeight = Math.min(height - 8, Math.max(95, 46 + contentHeight + footerHeight));
        if (page.pager().index() >= 0) {
            panelHeight = Math.min(height - 8, 200);
            footerHeight = 30;
        }
        top = (height - panelHeight) / 2;
        bodyTop = top + 32;
        footerTop = top + panelHeight - footerHeight;
        bodyEnd = footerTop - 7;
        int primaryWidth = hasSeed ? Math.max(88, inner / 2) : inner;
        if (hasSeed) {
            int seedWidth = primary >= 0 ? inner - primaryWidth - 12 : inner;
            if (focusedSeed != null) {
                seed = focusedSeed;
                seed.setX(left + 12);
                seed.setY(footerTop + 17);
                seed.setWidth(seedWidth);
            } else {
                seed = new EditBox(font,left + 12,footerTop + 17,seedWidth,19,page.inputLabel());
                seed.setMaxLength(20);
                seed.setValue(seedDraft);
            }
            seed.active = !submitted;
            footer.add(addWidget(seed));
        }
        if (primary >= 0) {
            var button = lobbyButton(primary, left + 12 + inner - primaryWidth,
                    footerTop + (hasSeed ? 16 : 8), primaryWidth, 20, Face.PRIMARY);
            button.active &= !submitted;
            footer.add(addWidget(button));
        }
    }

    private DialogButton lobbyButton(int index, int x, int y, int w, int h, Face face) {
        var action = page.buttons().get(index);
        var button = new DialogButton(x,y,w,h,action.label(),face,action.icon(),() -> choose(index));
        button.active = action.enabled();
        boolean truncated = font.width(action.label()) > w - (action.icon().isEmpty() ? 14 : 36);
        if (truncated || !action.hint().getString().isEmpty()) {
            var tip = action.label().copy();
            if (!action.hint().getString().isEmpty()) tip.append("\n").append(action.hint());
            button.setTooltip(Tooltip.create(tip));
        }
        return button;
    }

    private ItemStack preview(AdventureDialogs.Action action) {
        int row = action.previewRow();
        return row >= 0 && row < page.lines().size() ? page.lines().get(row).icon() : ItemStack.EMPTY;
    }

    private void place(AbstractWidget widget, int offset) {
        widget.active &= !submitted;
        addWidget(widget);
        controls.add(new Positioned(widget, offset));
    }

    private void addHeader(int x, Component label, Face face, Runnable action) {
        var button = new DialogButton(x, top + 7, 20, 20, label, face, ItemStack.EMPTY, action);
        button.active = !submitted;
        button.setTooltip(Tooltip.create(label));
        header.add(addWidget(button));
    }

    private void choose(int index) {
        if (submitted || !page.buttons().get(index).enabled()) return;
        submitted = true;
        goingBack = index == backIndex;
        for (var child : children()) if (child instanceof AbstractWidget widget) widget.active = false;
        ClientPacketDistributor.sendToServer(new AdventureDialogs.Choice(page.id(), index, currentDraft()));
    }

    @Override public void removed() {
        if (!submitted && Minecraft.getInstance().getConnection() != null)
            ClientPacketDistributor.sendToServer(new AdventureDialogs.Choice(page.id(), -1, ""));
        super.removed();
    }

    @Override boolean handleKey(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_PAGEDOWN) {
            int delta = key == InputConstants.KEY_PAGEUP ? -1 : 1;
            if (page.pager().index() >= 0) {
                if (!event.repeat()) choose(page.pager().index() + (delta > 0 ? 1 : 0));
            } else applyScroll(scroll + delta * Math.max(22, bodyEnd - bodyTop - 22));
            return true;
        }
        if ((seed == null || getFocused() != seed) && (key == InputConstants.KEY_HOME || key == InputConstants.KEY_END)) {
            applyScroll(key == InputConstants.KEY_HOME ? 0 : maxScroll());
            return true;
        }
        return super.handleKey(event);
    }

    @Override public void onClose() {
        if (backIndex >= 0) choose(backIndex);
        else closeToGame();
    }

    @Override boolean waiting() { return submitted; }

    @Override public void extractBackground(GuiGraphicsExtractor g) {
        super.extractBackground(g);
        int right = left+panelWidth;
        ExpeditionUi.popup(g,left,top,panelWidth,panelHeight);
        ExpeditionUi.title(g,font,title,left+33,right-33,top+17,ExpeditionUi.TEXT);
        if (page.lobby()) {
            if (lobbyDivider != 0) g.fill(lobbyDivider,bodyTop,lobbyDivider+1,bodyEnd,0xff555555);
            if (seed != null) ExpeditionUi.title(g,font,page.inputLabel(),seed.getX(),seed.getRight(),footerTop+8,ExpeditionUi.TEXT);
        }

        g.enableScissor(left + 6, bodyTop, right - 6, bodyEnd);
        for (var row : rows) {
            int y = bodyTop + row.y - scroll;
            int x = left + (page.lobby() ? 12 : 14);
            int w = page.lobby() ? summaryWidth : panelWidth - 28;
            int h = Math.max(page.lobby() || !row.icon.isEmpty() ? 16 : 0, row.text.size()*11)+7;
            if (y+h <= bodyTop || y >= bodyEnd) continue;
            if (page.lobby() || rows.size()>1) g.fill(x,y,x+w,y+h,0x48000000);
            x += 7;
            if (!row.icon.isEmpty()) {
                g.item(row.icon,x,y+(h-16)/2);
                x += 22;
            }
            y += (h-row.text.size()*11)/2;
            for (var line : row.text) {
                g.text(font, line, x, y + 1, ExpeditionUi.TEXT, false);
                y += 11;
            }
        }
        if (seed != null && !page.lobby()) for (int i = 0; i < seedLines.size(); i++)
            g.text(font, seedLines.get(i), left + 14, bodyTop + seedLabelY + i * 11 - scroll, ExpeditionUi.TEXT, false);
        for (var control : controls) {
            if (control.widget.getBottom() > bodyTop && control.widget.getY() < bodyEnd)
                control.widget.extractRenderState(g);
        }
        g.disableScissor();
        bar.draw(g,scroll);
        for (var button : header) button.extractRenderState(g);
        if (page.pager().index() >= 0) {
            var number = Component.literal((page.pager().current() + 1) + " / " + page.pager().total());
            ExpeditionUi.title(g, font, number, left + 86, right - 86, pagerTop + 10, ExpeditionUi.TEXT);
        }
        for (var widget : footer) widget.extractRenderState(g);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        int mouseX = g.mouseX(), mouseY = g.mouseY();
        super.extractRenderState(g);
        for (var pos : controls) {
            if (!page.labeledIcons() && pos.widget instanceof DialogButton button && button.face == Face.TEXT && !button.icon.isEmpty()
                    && button.getY() < bodyEnd && button.getBottom() > bodyTop
                    && (button.isHovered() && mouseY >= bodyTop && mouseY < bodyEnd || button.isFocused() && minecraft.getLastInputType().isKeyboard())) {
                int x = button.isHovered() ? mouseX : button.getX() + button.getWidth() / 2;
                int y = button.isHovered() ? mouseY : button.getBottom();
                g.setTooltipForNextFrame(font, button.icon, x, y);
                return;
            }
        }
        if (mouseY < bodyTop || mouseY >= bodyEnd) return;
        int iconX = left + (page.lobby() ? 19 : 21);
        if (mouseX < iconX || mouseX >= iconX+16) return;
        for (var row : rows) {
            int y = bodyTop + row.y - scroll + (Math.max(16,row.text.size()*11)+7-16)/2;
            if (!row.icon.isEmpty() && mouseY >= y && mouseY < y + 16) {
                g.setTooltipForNextFrame(font, row.icon, mouseX, mouseY);
                return;
            }
        }
    }

    @Override boolean isNavigation(MouseButtonEvent event) {
        return event.y() < bodyTop || (page.pager().index() >= 0 && event.y() >= pagerTop);
    }

    @Override boolean handleClick(MouseButtonEvent event, boolean doubleClick) {
        double x = event.x(), y = event.y();
        if (event.isLeftMouse() && bar.press(x,y,scroll)) {
            applyScroll(bar.offset(y));
            return true;
        }
        if (!footer.isEmpty() && y >= bodyEnd) {
            for (var control : footer) if (control.mouseClicked(event, doubleClick)) {
                setFocused(control);
                setDragging(true);
                return true;
            }
            return false;
        }
        if (y >= bodyTop && y < bodyEnd && x >= left + 6 && x < left + panelWidth - 6) {
            if (getFocused() == seed && seed != null && !seed.isMouseOver(x, y)) clearFocus();
            return super.handleClick(event, doubleClick);
        }
        for (var action : header) {
            if (action.mouseClicked(event, doubleClick)) {
                setFocused(action);
                return true;
            }
        }
        return false;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!bar.dragging()) return super.mouseDragged(event,dx,dy);
        applyScroll(bar.offset(event.y()));
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (!bar.dragging()) return super.mouseReleased(event);
        bar.release();
        return true;
    }

    private int maxScroll() { return Math.max(0, contentHeight - (bodyEnd - bodyTop)); }

    private void applyScroll(int requested) {
        scroll = Math.clamp(requested, 0, maxScroll());
        for (var control : controls) control.widget.setY(bodyTop + control.offset - scroll);
    }

    @Override protected void changeFocus(ComponentPath path) {
        super.changeFocus(path);
        for (var control : controls) {
            if (control.widget != getFocused()) continue;
            if (control.widget.getY() < bodyTop) applyScroll(control.offset);
            else if (control.widget.getBottom() > bodyEnd) applyScroll(control.offset + control.widget.getHeight() - (bodyEnd - bodyTop));
            return;
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (page.pager().index() >= 0 && x >= left && x < left + panelWidth && dy != 0
                && y >= pagerTop && y < top + panelHeight) {
            choose(page.pager().index() + (dy < 0 ? 1 : 0));
            return true;
        }
        if (x >= left && x < left + panelWidth && y >= bodyTop && y < bodyEnd && maxScroll() > 0) {
            applyScroll(scroll - (int)Math.round(dy * 22));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    private final class DialogButton extends Button {
        private final Face face;
        private final ItemStack icon;

        DialogButton(int x, int y, int w, int h, Component label, Face face, ItemStack icon, Runnable action) {
            super(x, y, w, h, label, button -> action.run(), DEFAULT_NARRATION);
            this.face = face;
            this.icon = icon;
        }

        @Override protected void extractContents(GuiGraphicsExtractor g) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            extractDefaultSprite(g);
            int color = active ? ExpeditionUi.TEXT : ExpeditionUi.DIM;
            if (face == Face.BACK || face == Face.CLOSE) {
                ExpeditionUi.navigation(g,x+w/2,y+h/2,face==Face.BACK,color);
            } else if (face == Face.ITEM) {
                g.item(icon,x+(w-16)/2,y+(h-16)/2);
            } else if (icon.isEmpty()) {
                extractDefaultLabel(g.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
            } else {
                int labelWidth = font.width(getMessage());
                int ix = face == Face.PRIMARY ? x+Math.max(5,(w-labelWidth-21)/2) : x+5;
                g.item(icon,ix,y+(h-16)/2);
                int tx = ix+21;
                if (labelWidth <= x+w-5-tx) {
                    g.text(font,getMessage(),tx,y+(h-font.lineHeight)/2,color);
                } else {
                    g.textRenderer().acceptScrollingWithDefaultCenter(getMessage().copy().withColor(color),tx,x+w-5,y,y+h);
                }
            }
        }
    }
}
