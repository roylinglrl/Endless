package dev.endless.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.endless.player.ArsenalItems;
import dev.endless.mixin.CodexGuiAccess;
import dev.endless.ui.Codex;
import dev.endless.ui.AdventureDialogs;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import dev.endless.ui.Codex.Page;
import dev.endless.ui.Codex.Section;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.joml.Matrix3x2f;

/** A single open spread owns the selection, list position and reading scale. */
public final class CodexScreen extends MenuScreen {
    private static final int INK = ExpeditionUi.INK, MUTED = 0xff555555;
    private static final Identifier TAB = Identifier.withDefaultNamespace("container/creative_inventory/tab_top_unselected_2");
    private static final Identifier ACTIVE_TAB = Identifier.withDefaultNamespace("container/creative_inventory/tab_top_selected_2");
    private static final int ROW_HEIGHT = 21;
    private static final Identifier CRICKET_ICON = Identifier.fromNamespaceAndPath("endless", "codex/round_cricket");
    private static final Identifier HEART = Identifier.fromNamespaceAndPath("endless", "codex/heart");
    private static final Identifier KNIFE = Identifier.fromNamespaceAndPath("endless", "codex/knife");
    private final CodexMobPreview preview = new CodexMobPreview();
    private final List<Control> rows = new ArrayList<>();
    private final List<Control> filters = new ArrayList<>();
    private Set<String> discovered;
    private List<Codex.KitGear> kitGear;
    private Set<String> enemyEntries;
    private List<Page> relicPages;
    private List<Codex.AffixPage> affixes;
    private List<Codex.GearPower> powers;
    private Section section = Section.ENEMIES;
    private AffixFilter affixFilter = AffixFilter.ALL;
    private List<Page> entries;
    private List<ItemStack> icons;
    private List<FormattedCharSequence> body = List.of();
    private long knownCount;
    private int selection, firstRow, firstLine, zoom;
    private int left, top, right, bottom, spine, paperTop, rowY;
    private Control smaller, larger;
    private final ExpeditionUi.Scrollbar listBar = new ExpeditionUi.Scrollbar();
    private final ExpeditionUi.Scrollbar detailBar = new ExpeditionUi.Scrollbar();
    private record Position(String id, int row, int line) {}
    record Bookmark(Section section, AffixFilter filter, int zoom, java.util.Map<String, Position> positions) {}

    @Override void rememberView() {
        remember();
        history.book = new Bookmark(section, affixFilter, zoom, java.util.Map.copyOf(positions));
    }
    private final java.util.Map<String, Position> positions = new java.util.HashMap<>();
    private boolean returning;
    private boolean revealAll;
    private long navigation;

    private enum AffixFilter {
        ALL(""), REGULAR("regular"), SPECIAL("special");

        final String kind;
        AffixFilter(String kind) { this.kind = kind; }
        Component title() { return Component.translatable("endless.codex.filter."+name().toLowerCase(java.util.Locale.ROOT)); }
    }

    private CodexScreen(Codex.Snapshot snapshot) {
        super(Component.translatable("endless.codex.title"));
        var saved = history.book;
        if (saved != null) {
            section = saved.section;
            affixFilter = saved.filter;
            zoom = saved.zoom;
            positions.putAll(saved.positions);
        }
        applySnapshot(snapshot);
        restorePosition();
    }

    public static void open(Codex.Snapshot snapshot) {
        var client = Minecraft.getInstance();
        if (client.gui.screen() instanceof CodexScreen book && book.navigation == snapshot.navigation()) {
            book.applySnapshot(snapshot);
            book.refresh();
        } else {
            client.gui.setScreen(new CodexScreen(snapshot));
        }
    }

    @Override protected void init() {
        int w = Math.min(520, width - 12);
        int h = Math.min(316, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        spine = left + Math.max(116, w * 36 / 100);
        rows.clear();
        filters.clear();
        var sections = Section.values();
        int tabWidth = 26;
        int menuX = right-25;
        int tabX = left+29;
        int tabY = top;
        paperTop = top+28;
        rowY = paperTop+29;
        for (Section tab : sections) {
            Control button = control(tabX, tabY, tabWidth, 28, tab.title(), () -> chooseSection(tab));
            button.tab = tab;
            button.icon = (switch (tab) {
                case ENEMIES -> Items.ZOMBIE_HEAD;
                case WEAPONS -> ArsenalItems.TRAIL_SWORD.get(); case ARMOR -> Items.IRON_CHESTPLATE;
                case CHARMS -> ArsenalItems.SPARK_HEART.get(); case SPELLS -> ArsenalItems.LIGHTNING.get();
                case SUPPLIES -> Items.BREAD; case AFFIXES -> ArsenalItems.RUNE.get(); case RELICS -> Items.BOOK;
            }).getDefaultInstance();
            button.setTooltip(Tooltip.create(button.getMessage()));
            tabX += tabWidth;
        }
        if (navigation > 0) {
            Component back = Component.translatable("gui.back");
            control(left + 4, top + 5, 20, 20, back, this::onClose).setTooltip(Tooltip.create(back));
        }
        Component close = Component.translatable("ui.endless.close");
        control(menuX, top + 5, 20, 20, close, this::closeToGame).setTooltip(Tooltip.create(close));
        int filterX = left + 11;
        int available = spine-10-filterX;
        int fixedWidth = available/AffixFilter.values().length;
        int needed = 0;
        for (AffixFilter filter : AffixFilter.values()) needed += font.width(filter.title())+9;
        for (AffixFilter filter : AffixFilter.values()) {
            int filterWidth = needed > available ? fixedWidth-1 : font.width(filter.title())+8;
            Control button = control(filterX, paperTop + 7, filterWidth, 17, filter.title(), () -> chooseFilter(filter));
            button.filter = filter;
            if (font.width(filter.title()) > filterWidth-2) button.setTooltip(Tooltip.create(filter.title()));
            filters.add(button);
            filterX += filterWidth + 1;
        }
        int count = Math.max(1, (bottom - 14 - rowY) / ROW_HEIGHT);
        for (int i = 0; i < count; i++) {
            int row = i;
            Control button = control(left + 11, rowY + i * ROW_HEIGHT, spine - left - 24, ROW_HEIGHT - 1,
                    Component.empty(), () -> select(firstRow + row));
            button.row = row;
            rows.add(button);
        }
        smaller = control(right - 76, bottom - 27, 17, 15, Component.translatable("endless.codex.zoom_out"), () -> setZoom(zoom - 1));
        smaller.glyph = "−"; smaller.setTooltip(Tooltip.create(smaller.getMessage()));
        larger = control(right - 28, bottom - 27, 17, 15, Component.translatable("endless.codex.zoom_in"), () -> setZoom(zoom + 1));
        larger.glyph = "+"; larger.setTooltip(Tooltip.create(larger.getMessage()));
        refresh();
    }

    private Control control(int x, int y, int w, int h, Component text, Runnable action) {
        return addRenderableWidget(new Control(x, y, w, h, text, action));
    }

    private void chooseSection(Section next) {
        if (section == next) return;
        remember();
        section = next;
        restore();
    }

    private void loadEntries() {
        entries = switch (section) {
            case ENEMIES -> Codex.enemyPages(enemyEntries);
            case RELICS -> relicPages;
            case AFFIXES -> Codex.affixPages(affixFilter == AffixFilter.ALL ? affixes
                    : affixes.stream().filter(affix -> affix.kind().equals(affixFilter.kind)).toList());
            default -> Codex.pages(section, kitGear, discovered);
        };
        icons = entries.stream().map(Codex.Page::iconStack).toList();
    }

    private void chooseFilter(AffixFilter next) {
        if (affixFilter == next) return;
        remember();
        affixFilter = next;
        restore();
    }

    private String indexKey() {
        return section == Section.AFFIXES ? section.name()+affixFilter.name() : section.name();
    }

    private void remember() {
        positions.put(indexKey(),new Position(entries.isEmpty() ? "" : entries.get(selection).id(), firstRow, firstLine));
    }

    private void restore() {
        loadEntries();
        restorePosition();
        refresh();
    }

    private void restorePosition() {
        var saved = positions.getOrDefault(indexKey(), new Position("", 0, 0));
        selectId(saved.id);
        firstRow = saved.row;
        firstLine = saved.line;
    }

    private void selectId(String id) {
        selection = 0;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(id)) { selection = i; break; }
        }
    }

    private void applySnapshot(Codex.Snapshot snapshot) {
        String selectedId = entries == null || entries.isEmpty() ? "" : entries.get(selection).id();
        navigation = snapshot.navigation();
        revealAll = snapshot.revealAll();
        discovered = Set.copyOf(snapshot.discoveries());
        var enemies = new java.util.HashSet<>(snapshot.enemyEntries());
        enemies.addAll(discovered);
        enemyEntries = Set.copyOf(enemies);
        kitGear = snapshot.gear();
        affixes = snapshot.affixes();
        powers = snapshot.powers();
        relicPages = snapshot.relics().stream().map(Codex.RelicPage::page).toList();
        loadEntries();
        selectId(selectedId);
    }

    private void select(int index) {
        if (selection == index) return;
        selection = index;
        firstLine = 0;
        refresh();
    }

    private void setZoom(int value) {
        int oldSize = Math.max(1,body.size()), anchor = firstLine;
        zoom = Math.clamp(value, 0, 2);
        refresh();
        firstLine = Math.min(maxLine(),Math.round((float)anchor*body.size()/oldSize));
    }

    private float scale() { return 1 + zoom * 0.25f; }
    private int maxRow() { return Math.max(0, entries.size() - rows.size()); }
    private int previewTop() { return paperTop + 10; }
    private int previewWidth() { return Math.min(142, (right - spine - 20) * 45 / 100); }
    private int previewHeight() {
        if (!preview.available()) return 0;
        return Math.min(112, (detailBottom() - previewTop() - 32) * 55 / 100);
    }
    private int detailTop() { return preview.available() ? previewTop() + previewHeight() + 32 : paperTop + 64; }
    private int maxLine() { return Math.max(0,body.size()-visibleLines()); }
    private int detailBottom() { return bottom - 34; }
    private boolean known(Page page) {
        return page.id().equals(Codex.CHAIN_LIGHTNING) || page.id().equals(Codex.ROUND_CRICKET) || discovered.contains(page.id());
    }
    private boolean visible(Page page) { return revealAll || known(page); }
    private String pageName(Page page) {
        return visible(page) ? page.name() : Component.translatable("endless.codex.hidden_name").getString();
    }

    private void refresh() {
        firstRow = Math.clamp(firstRow, 0, maxRow());
        knownCount = entries.stream().filter(this::known).count();
        Page selected = entries.isEmpty() ? null : entries.get(selection);
        preview.select(selected != null && section == Section.ENEMIES && visible(selected) ? selected.id() : null);
        int textWidth = Math.max(1, (int)((right - spine - 24) / scale()));
        body = entries.isEmpty() ? List.of() : font.split(detail(entries.get(selection)), textWidth);
        firstLine = Math.clamp(firstLine, 0, maxLine());
        listBar.layout(spine-9,rowY,rowY+rows.size()*ROW_HEIGHT-1,rows.size(),maxRow());
        detailBar.layout(right-10,detailTop(),detailBottom(),visibleLines(),maxLine());
        for (Control filter : filters) filter.setVisible(section == Section.AFFIXES);
        if (smaller != null) smaller.active = zoom > 0 && !entries.isEmpty();
        if (larger != null) larger.active = zoom < 2 && !entries.isEmpty();
        refreshRows();
    }

    private void refreshRows() {
        for (Control row : rows) {
            int index = firstRow + row.row;
            row.setVisible(index < entries.size());
            if (row.isVisible()) {
                Page page = entries.get(index);
                row.setMessage(Component.translatable("endless.codex.status_entry", pageName(page), status(page)));
                row.setTooltip(font.width(pageName(page)) > row.getWidth()-36 ? Tooltip.create(Component.literal(pageName(page))) : null);
            }
        }

    }

    private Component detail(Page page) {
        if (!visible(page)) return Component.empty();
        String power = Codex.powerDetail(page, affixes, powers);
        return Component.literal(power.isEmpty() ? page.detail() : page.detail() + "\n\n" + power);
    }

    private Component status(Page page) {
        return Component.translatable(known(page) ? "endless.codex.known" : "endless.codex.unknown");
    }

    public static void dismiss(long id) {
        var client = Minecraft.getInstance();
        if (client.gui.screen() instanceof CodexScreen book && Math.abs(book.navigation) == id) client.gui.setScreen(null);
    }

    @Override public void onClose() {
        if (returning) return;
        if (navigation > 0 && Minecraft.getInstance().getConnection() != null) {
            returning = true;
            ClientPacketDistributor.sendToServer(new AdventureDialogs.Choice(navigation,0,""));
        } else super.onClose();
    }

    @Override public void removed() {
        preview.select(null);
        if (!returning && navigation != 0 && Minecraft.getInstance().getConnection() != null)
            ClientPacketDistributor.sendToServer(new AdventureDialogs.Choice(Math.abs(navigation),-1,""));
        super.removed();
    }

    @Override boolean waiting() { return returning; }

    @Override public void extractBackground(GuiGraphicsExtractor g) {
        super.extractBackground(g);
        ExpeditionUi.frame(g,left,paperTop,right-left,bottom-paperTop);
        int tabEnd = left+29+26*Section.values().length;
        if (tabEnd+font.width(title)+12 <= right-25) {
            int x = (tabEnd+right-25-font.width(title))/2;
            g.fill(x-4,top+7,x+font.width(title)+4,top+23,0x80000000);
            g.text(font,title,x,top+11,ExpeditionUi.TEXT,false);
        }
        if (section != Section.AFFIXES) g.text(font,section.title(),left+12,paperTop+11,INK,false);
        String count = knownCount + " / " + entries.size();
        int countX = spine - 10 - font.width(count);
        if (section != Section.AFFIXES || countX > filters.getLast().getRight() + 3)
            g.text(font, count, countX, paperTop + 11, MUTED, false);
        int listHeight = rows.size()*ROW_HEIGHT-1;
        ExpeditionUi.inset(g,left+9,rowY-2,spine-left-12,listHeight+4,0xff8b8b8b);
        listBar.draw(g,firstRow);
        if (!entries.isEmpty()) extractPage(g);
    }

    private int visibleLines() {
        return Math.max(1, (int)((detailBottom() - detailTop()) / (12 * scale())));
    }

    private void extractPage(GuiGraphicsExtractor g) {
        Page page = entries.get(selection);
        int x = spine + 8, y = paperTop + 10;
        if (preview.available()) {
            extractMob(g, page, x, y, right - 12);
        } else {
            extractHeading(g, page, x, y, right - 12);
        }
        extractDetail(g, x);
    }

    private void extractMob(GuiGraphicsExtractor g, Page page, int x, int y, int end) {
        int w = previewWidth(), h = previewHeight();
        ExpeditionUi.inset(g, x, y, w, h, 0xff8b8b8b);
        preview.draw(g, x+1, y+1, w-2, h-2);
        int tx = x + w + 12;
        int mid = y + h / 2;
        var name = Component.literal(pageName(page)).withStyle(net.minecraft.ChatFormatting.BOLD);
        if (font.width(name) <= end - tx) g.text(font, name, tx, mid-23, INK, false);
        else g.textRenderer().acceptScrollingWithDefaultCenter(name.withColor(INK), tx, end, mid-27, mid-10);
        if (known(page)) g.text(font, status(page), tx, mid-8, 0xff226622, false);
        String health = preview.health();
        int attackX = tx + Math.max(38, 22 + font.width(health));
        drawStat(g, HEART, health, tx, mid+13);
        drawStat(g, KNIFE, preview.damage(), attackX, mid+13);

        var label = Component.translatable("endless.codex.description");
        int labelY = y + h + 12;
        g.text(font, label, x, labelY, INK, false);
        divider(g, x + font.width(label) + 6, end, labelY + 4);
    }

    private void drawStat(GuiGraphicsExtractor g, Identifier icon, String value, int x, int y) {
        g.blitSprite(GuiPipeline.TEXTURED, icon, x, y, 8, 8);
        g.text(font, value, x+12, y, INK, false);
    }

    private static void divider(GuiGraphicsExtractor g, int x, int end, int y) {
        g.fill(x,y,end,y+1,0xff8b8b8b);
        g.fill(x,y+1,end,y+2,0xffffffff);
    }

    private void extractHeading(GuiGraphicsExtractor g, Page page, int x, int y, int end) {
        ExpeditionUi.inset(g,x+1,y+1,38,38,0xff8b8b8b);
        g.pose().pushMatrix();
        g.pose().translate(x + 4, y + 4);
        g.pose().scale(2f, 2f);
        drawPageIcon(g, selection, 0, 0);
        g.pose().popMatrix();
        int tx = x+46;
        var heading = Component.literal(pageName(page));
        if (font.width(heading) <= end-tx) g.text(font,heading,tx,y+7,INK,false);
        else g.textRenderer().acceptScrollingWithDefaultCenter(heading.withColor(INK),tx,end,y+3,y+20);
        if (!revealAll || known(page)) g.text(font,status(page),tx,y+23,known(page) ? 0xff226622 : MUTED,false);
        divider(g, x, end, y+45);
    }

    private void extractDetail(GuiGraphicsExtractor g, int x) {
        int visible = visibleLines();
        g.enableScissor(x-1, detailTop()-1, right - 12, detailBottom());
        g.pose().pushMatrix();
        g.pose().translate(x, detailTop());
        g.pose().scale(scale(), scale());
        for (int i = firstLine; i < Math.min(body.size(), firstLine + visible); i++) {
            g.text(font, body.get(i), 0, 12 * (i - firstLine), INK, false);
        }
        g.pose().popMatrix();
        g.disableScissor();
        detailBar.draw(g,firstLine);
        String percent = (100 + 25 * zoom) + "%";
        g.text(font, percent, right - 44 - font.width(percent) / 2, bottom - 23, MUTED, false);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0) return false;
        int step = dy > 0 ? -1 : 1;
        if (x > left && x < spine && y >= rowY && y < bottom - 8) {
            firstRow = Math.clamp(firstRow+step,0,maxRow());
            refreshRows();
            return true;
        }
        if (x >= spine && x < right && y >= paperTop && y < detailBottom()) {
            firstLine = Math.clamp(firstLine + step, 0, maxLine());
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override boolean handleKey(KeyEvent event) {
        int key = event.key();
        if (entries.isEmpty() || ((key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN)
                && getFocused() != null && !rows.contains(getFocused()))) return super.handleKey(event);
        int index = switch (key) {
            case InputConstants.KEY_UP -> Math.max(0,selection-1);
            case InputConstants.KEY_DOWN -> Math.min(entries.size()-1,selection+1);
            case InputConstants.KEY_HOME -> 0;
            case InputConstants.KEY_END -> entries.size() - 1;
            case InputConstants.KEY_PAGEUP -> Math.max(0, selection - rows.size());
            case InputConstants.KEY_PAGEDOWN -> Math.min(entries.size() - 1, selection + rows.size());
            default -> -1;
        };
        if (index < 0) return super.handleKey(event);
        firstRow = Math.clamp(firstRow, index - rows.size() + 1, index);
        select(index);
        setFocused(rows.get(index - firstRow));
        return true;
    }

    @Override boolean handleClick(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if (button == InputConstants.MOUSE_BUTTON_LEFT && mx >= spine+8 && mx < spine+8+previewWidth()
                && my >= previewTop() && my < previewTop()+previewHeight()) {
            preview.startDrag();
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT
                && (listBar.press(mx,my,firstRow) || detailBar.press(mx,my,firstLine))) {
            dragTo(my);
            return true;
        }
        return super.handleClick(event,doubleClick);
    }

    private void dragTo(double y) {
        if (listBar.dragging()) {
            firstRow = listBar.offset(y);
            refreshRows();
        } else firstLine = detailBar.offset(y);
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (preview.dragging()) {
            preview.rotate(dx);
            return true;
        }
        if (!listBar.dragging() && !detailBar.dragging()) return super.mouseDragged(event,dx,dy);
        dragTo(event.y());
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (preview.dragging()) {
            preview.release();
            return true;
        }
        if (!listBar.dragging() && !detailBar.dragging()) return super.mouseReleased(event);
        listBar.release();
        detailBar.release();
        return true;
    }

    public static final class Silhouette extends TrackingItemStackRenderState {
        @Override public boolean isOversizedInGui() { return false; }
    }

    private void drawPageIcon(GuiGraphicsExtractor graphics, int index, int x, int y) {
        var stack = icons.get(index);
        if (visible(entries.get(index))) {
            var id=entries.get(index).id();
            if (id.equals(Codex.ROUND_CRICKET)) {
                graphics.blitSprite(GuiPipeline.TEXTURED, CRICKET_ICON, x, y, 16, 16);
                return;
            }
            if (id.startsWith("affix.endless:expedition/")) {
                var affix=id.substring("affix.endless:expedition/".length());
                if (dev.endless.player.StormWeapons.electricAffix(affix)) {
                    graphics.blitSprite(net.minecraft.client.gui.GuiPipeline.TEXTURED,
                            net.minecraft.resources.Identifier.fromNamespaceAndPath("endless","affix/"+affix),x,y,16,16);
                    return;
                }
            }
            graphics.item(stack, x, y);
            return;
        }
        var client = Minecraft.getInstance();
        var silhouette = new Silhouette();
        client.getItemModelResolver().updateForTopItem(silhouette, stack, ItemDisplayContext.GUI, client.level, client.player, 0);
        ((CodexGuiAccess)graphics).endless$renderState().addItem(
                new GuiItemRenderState(new Matrix3x2f(graphics.pose()), silhouette, x, y, null));
    }

    private final class Control extends AbstractButton {
        private final Runnable action;
        private Section tab;
        private AffixFilter filter;
        private int row = -1;
        private ItemStack icon;
        private String glyph;

        Control(int x, int y, int w, int h, Component label, Runnable action) {
            super(x, y, w, h, label);
            this.action = action;
        }

        @Override public void onPress(InputWithModifiers input) { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override protected void extractContents(GuiGraphicsExtractor g) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hover = isHighlighted();
            if (row >= 0) {
                Page page = entries.get(firstRow + row);
                boolean selected = selection == firstRow + row;
                if (selected) {
                    g.fill(x,y,x+w,y+h,0xff404040);
                    g.outline(x,y,w,h,0xffffffff);
                } else if (hover) g.fill(x,y,x+w,y+h,0x60ffffff);
                drawPageIcon(g,firstRow+row,x+3,y+2);
                g.text(font,font.plainSubstrByWidth(pageName(page),w-36),x+23,y+6,
                        selected ? ExpeditionUi.TEXT : 0xff151515,false);
                if (known(page)) {
                    g.fill(x+w-9,y+h/2-2,x+w-5,y+h/2+2,selected ? 0xff55ff55 : 0xff125b12);
                }
                if (isFocused()) g.outline(x,y,w,h,0xffffffff);
                return;
            }
            if (tab != null) {
                boolean selected = tab == section;
                if (!selected) g.enableScissor(x,y,x+w,paperTop);
                g.blitSprite(GuiPipeline.TEXTURED,selected ? ACTIVE_TAB : TAB,x,y,26,32);
                if (!selected) g.disableScissor();
                if (hover && !selected) g.fill(x+3,y+5,x+w-3,y+h-2,0x60ffffff);
                g.item(icon,x+5,y+8);
                if (isFocused()) g.outline(x+3,y+5,w-6,21,0xffffffff);
                return;
            }
            if (filter != null && filter == affixFilter) {
                ExpeditionUi.inset(g,x,y,w,h,0xff383838);
            } else extractDefaultSprite(g);
            int color = active ? ExpeditionUi.TEXT : ExpeditionUi.DIM;
            if (y < paperTop) ExpeditionUi.navigation(g,x+w/2,y+h/2,x < spine,color);
            else {
                var caption = glyph == null ? getMessage() : Component.literal(glyph);
                ExpeditionUi.title(g,font,caption,x+2,x+w-2,y+h/2,color);
            }
        }
    }
}
