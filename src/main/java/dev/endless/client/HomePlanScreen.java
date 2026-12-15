package dev.endless.client;

import dev.endless.housing.HomeTemplates;
import dev.endless.housing.RoomModel;
import dev.endless.ui.HomePlan;
import dev.endless.ui.UiText;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.joml.Vector2f;
import com.mojang.blaze3d.platform.InputConstants;

public final class HomePlanScreen extends MenuScreen {
    private static final int TEXT = ExpeditionUi.TEXT;
    private static final ItemStack EMERALD = new ItemStack(Items.EMERALD);
    private enum Stage { ESTATE, CATALOG, DRAFT }
    private enum Kind { NORMAL, ANCHOR, CARD }

    private HomePlan.View view;
    private Stage stage = Stage.ESTATE;
    private HomePlan.Spot site;
    private HomePlan.Product draft;
    private List<HomePlan.Product> products;
    private final List<Control> anchors = new ArrayList<>();
    private Control confirmButton;
    private int rotation, page, left, right, top, bottom, pageSize, footer;
    private int noticeHeight;
    private float yaw = 140, pitch = 32, zoom = 1;
    private boolean dragging, pending, returning;

    private HomePlanScreen(HomePlan.View view) {
        super(t("title"));
        this.view = view;
    }

    public static void open(HomePlan.View view) {
        var mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof HomePlanScreen screen && screen.view.id() == view.id()) {
            screen.view = view;
            screen.pending = false;
            if (screen.site != null && !view.edges().contains(screen.site)) screen.overview();
            else screen.rebuildWidgets();
        } else mc.gui.setScreen(new HomePlanScreen(view));
    }

    public static void dismiss(long id) {
        var mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof HomePlanScreen screen && screen.view.id() == id) mc.gui.setScreen(null);
    }

    private void overview() {
        stage = Stage.ESTATE;
        site = null;
        draft = null;
        rotation = 0;
        rebuildWidgets();
    }

    private void chooseSite(HomePlan.Spot spot) {
        if (pending) return;
        site = spot;
        stage = Stage.CATALOG;
        draft = null;
        rebuildWidgets();
    }

    private void preview(HomePlan.Product product) {
        draft = product;
        rotation = 0;
        stage = Stage.DRAFT;
        HomePlanModels.request(view.id(), product.id());
        rebuildWidgets();
    }

    @Override protected void init() {
        products = view.products().stream().filter(p -> !HomeTemplates.STARTER.equals(p.id())).toList();
        if (draft != null) {
            var live = products.stream().filter(p -> p.id().equals(draft.id())).findFirst();
            if (live.isEmpty()) { draft = null; stage = site == null ? Stage.ESTATE : Stage.CATALOG; }
            else draft = live.get();
        }
        anchors.clear();
        confirmButton = null;
        dragging = false;
        left = width >= 480 ? 18 : 7;
        right = width - left;
        top = 32;
        footer = height - 27;
        noticeHeight = view.notice() == null || view.notice().isEmpty() ? 0 : 16;
        bottom = footer - 7 - noticeHeight;
        if (stage == Stage.CATALOG) {
            initCatalog();
        } else {
            initScene();
        }
        iconControl("←",Component.translatable("gui.back"),left,6,21,19,this::onClose);
        iconControl("×",Component.translatable("ui.endless.close"),right-21,6,21,19,this::closeToGame);
    }

    private void initCatalog() {
        int columns = right-left >= 306 ? 3 : 2;
        int rows = bottom-top >= 137 ? 2 : 1;
        int first = page*pageSize;
        pageSize = columns * rows;
        page = first/pageSize;
        page = Math.clamp(page, 0, Math.max(0,(products.size() - 1) / pageSize));
        int cardW = (right - left - 12 - (columns - 1) * 5) / columns;
        int cardH = (bottom - top - 10 - (rows - 1) * 5) / rows;
        for (int i = 0; i < pageSize && page * pageSize + i < products.size(); i++) {
            var product = products.get(page * pageSize + i);
            int x = left + 6 + i % columns * (cardW + 5);
            int y = top + 5 + i / columns * (cardH + 5);
            var card = addControl(roomName(product), x, y, cardW, cardH, Kind.CARD, () -> preview(product));
            card.product = product;
            card.viewport = i + 1;
            int amount = font.width(product.stock()>0 ? t("owned").getString() : Integer.toString(product.price()));
            if (font.width(card.getMessage()) > cardW-amount-(product.stock()==0 ? 29 : 15))
                card.setTooltip(Tooltip.create(card.getMessage()));
            HomePlanModels.request(view.id(), product.id());
        }
        iconControl("‹",t("previous"), right - 45, footer, 20, 19, () -> changePage(-1)).active = page > 0;
        iconControl("›",t("next"), right - 20, footer, 20, 19, () -> changePage(1)).active = (page+1) * pageSize < products.size();
    }

    private void changePage(int delta) {
        page = Math.clamp(page+delta,0,Math.max(0,(products.size()-1)/pageSize));
        rebuildWidgets();
    }

    private void initScene() {
        if (stage == Stage.ESTATE) {
            for (var spot : view.edges()) {
                var plus = addControl(t("add",spot.x(),spot.z()), 0, 0, 17, 17, Kind.ANCHOR, () -> chooseSite(spot));
                plus.spot = spot;
                plus.setTooltip(Tooltip.create(plus.getMessage()));
                int dx = 0, dz = 0, neighbors = 0;
                for (var tile : view.rooms()) {
                    int sx = tile.x() - spot.x(), sz = tile.z() - spot.z();
                    if (Math.abs(sx) + Math.abs(sz) == 1) {
                        dx += sx;
                        dz += sz;
                        neighbors++;
                    }
                }
                plus.anchorX = 16 * (spot.x() - view.centerX()) + 5f * dx / Math.max(1, neighbors);
                plus.anchorZ = 16 * (spot.z() - view.centerZ()) + 5f * dz / Math.max(1, neighbors);
                anchors.add(plus);
            }
            int x = left;
            for (var dir : List.of(new Nav("←","west", -1, 0), new Nav("↑","north", 0, -1), new Nav("↓","south", 0, 1), new Nav("→","east", 1, 0))) {
                iconControl(dir.symbol(), t("pan."+dir.direction()), x, footer, 20, 19, () -> pan(dir.x(), dir.z()));
                x += 22;
            }
            iconControl("↶", t("orbit_left"), right - 94, footer, 22, 19, () -> yaw -= 30);
            iconControl("↷", t("orbit_right"), right - 70, footer, 22, 19, () -> yaw += 30);
            iconControl("−", t("zoom_out"), right - 45, footer, 21, 19, () -> adjustZoom(-1));
            iconControl("+", t("zoom_in"), right - 21, footer, 21, 19, () -> adjustZoom(1));
        } else {
            var cancel = Component.translatable("gui.cancel");
            addControl(cancel, left, footer, font.width(cancel)+16, 19, Kind.NORMAL, this::onClose);
            boolean affordable = draft.stock() > 0 || view.balance() >= draft.price();
            Component label = affordable ? (draft.stock() > 0 ? t("use_stock") : t("confirm",draft.price())) : t("too_costly");
            int confirmWidth = Math.min(right-left-font.width(cancel)-50,Math.max(83,font.width(label)+16));
            iconControl("↷",t("rotate_tile"), right-confirmWidth-27,footer,23,19, () -> rotation=(rotation+1)%4);
            confirmButton = addControl(label, right-confirmWidth,footer,confirmWidth,19,Kind.NORMAL,this::confirm);
            if (font.width(label)+10 > confirmWidth) confirmButton.setTooltip(Tooltip.create(label));
            confirmButton.active = affordable && !pending && HomePlanModels.template(view.id(), draft.id()) != null;
        }
    }

    private record Nav(String symbol, String direction, int x, int z) {}

    private Control iconControl(String glyph, Component label, int x, int y, int w, int h, Runnable click) {
        Control button = addControl(label, x,y,w,h,Kind.NORMAL,click);
        button.glyph = glyph;
        button.setTooltip(Tooltip.create(label));
        return button;
    }

    private Control addControl(Component label, int x, int y, int w, int h, Kind kind, Runnable click) {
        return addRenderableWidget(new Control(label,x,y,w,h,kind,click));
    }

    private void pan(int dx, int dz) {
        if (pending || stage != Stage.ESTATE) return;
        pending = true;
        ClientPacketDistributor.sendToServer(new HomePlan.Action(view.id(), HomePlan.PAN, view.centerX()+dx, view.centerZ()+dz, 0, HomeTemplates.STARTER));
    }

    private void confirm() {
        if (pending || draft == null || (draft.stock() == 0 && view.balance() < draft.price())) return;
        pending = true;
        ClientPacketDistributor.sendToServer(new HomePlan.Action(view.id(), HomePlan.PLACE, site.x(), site.z(), rotation, draft.id()));
        rebuildWidgets();
    }

    private void adjustZoom(double step) { zoom = Math.clamp((float)(zoom * Math.pow(1.16, step)), .45f, 3.2f); }

    private HomeSceneRenderer.Camera camera() {
        var unit = new HomeSceneRenderer.Camera(0, 0, 1, yaw, pitch);
        var spans = new Extent(unit, 21, 15);
        for (var tile : view.rooms()) {
            var model = HomePlanModels.room(view.id(), tile.x(), tile.z());
            if (model == null) model = HomePlanModels.template(view.id(), tile.template());
            spans.include(tile.x() - view.centerX(), tile.z() - view.centerZ(), model);
        }
        if (stage == Stage.DRAFT) {
            spans.include(site.x() - view.centerX(), site.z() - view.centerZ(),
                    HomePlanModels.template(view.id(), draft.id()));
        }
        float fit = Math.min((right - left - 24) / (2 * spans.x), (bottom - top - 18) / (2 * spans.y));
        return new HomeSceneRenderer.Camera((left + right) * .5f, (top + bottom) * .5f, Math.max(.08f, fit * zoom), yaw, pitch);
    }

    /** Project the occupied vertical range and both horizontal axes of a parcel into GUI space. */
    private static final class Extent {
        private final HomeSceneRenderer.Camera unit;
        private final float halfWidth, halfDepth, up;
        float x, y;

        Extent(HomeSceneRenderer.Camera unit, float x, float y) {
            this.unit = unit;
            this.x = x;
            this.y = y;
            var east = unit.project(8, 0, 0);
            var south = unit.project(0, 0, 8);
            halfWidth = Math.abs(east.x) + Math.abs(south.x);
            halfDepth = Math.abs(east.y) + Math.abs(south.y);
            up = unit.project(0, 1, 0).y;
        }

        void include(int dx, int dz, RoomModel model) {
            var center = unit.project(dx * 16, 0, dz * 16);
            float low = model == null ? -8 : model.minY() - model.floorY() - 1;
            float high = model == null ? 12 : model.maxY() - model.floorY() - 1;
            x = Math.max(x, Math.abs(center.x) + halfWidth);
            float vertical = Math.max(Math.abs(center.y + low * up), Math.abs(center.y + high * up));
            y = Math.max(y, vertical + halfDepth);
        }
    }

    private boolean insideScene(double x, double y) {
        return x > left + 1 && x < right - 1 && y > top + 1 && y < bottom - 1;
    }

    private void drawScene(GuiGraphicsExtractor g) {
        var cam = camera();
        g.enableScissor(left + 1, top + 1, right - 1, bottom - 1);
        for (int t = -48; t <= 48; t += 16) {
            line(g, cam.project(t, -.25f, -48), cam.project(t, -.25f, 48), 0x22ffffff);
            line(g, cam.project(-48, -.25f, t), cam.project(48, -.25f, t), 0x22ffffff);
        }
        var tiles = new ArrayList<HomeSceneRenderer.Tile>();
        for (var tile : view.rooms()) {
            var model = HomePlanModels.room(view.id(), tile.x(), tile.z());
            int turn = 0;
            if (model == null) {
                model = HomePlanModels.template(view.id(), tile.template());
                if (model == null) HomePlanModels.request(view.id(), tile.template());
                turn = tile.rotation();
            }
            if (model != null) {
                tiles.add(new HomeSceneRenderer.Tile(tile.x() - view.centerX(), tile.z() - view.centerZ(), turn, model));
            }
        }
        if (stage == Stage.DRAFT) {
            var candidate = HomePlanModels.template(view.id(),draft.id());
            confirmButton.active = !pending && candidate != null && (draft.stock() > 0 || draft.price() <= view.balance());
            if (candidate != null) {
                tiles.add(new HomeSceneRenderer.Tile(site.x() - view.centerX(), site.z() - view.centerZ(), rotation, candidate));
            }
        }
        HomeSceneRenderer.draw(g, 0, cam, tiles);
        if (stage == Stage.DRAFT) {
            float x = (site.x() - view.centerX()) * 16;
            float z = (site.z() - view.centerZ()) * 16;
            var nw = cam.project(x - 8, .5f, z - 8);
            var ne = cam.project(x + 8, .5f, z - 8);
            var se = cam.project(x + 8, .5f, z + 8);
            var sw = cam.project(x - 8, .5f, z + 8);
            line(g, nw, ne, 0xffffffff);
            line(g, ne, se, 0xffffffff);
            line(g, se, sw, 0xffffffff);
            line(g, sw, nw, 0xffffffff);
        }
        for (var plus : anchors) {
            float x = plus.anchorX, z = plus.anchorZ;
            var pt = cam.project(x, 2.5f, z);
            var base = cam.project(x, 0, z);
            plus.setPosition(Math.round(pt.x) - 8, Math.round(pt.y) - 13);
            plus.setVisible(insideScene(plus.getX(), plus.getY()) && insideScene(plus.getX() + 17, plus.getY() + 17));
            if (plus.isVisible()) line(g, new Vector2f(pt.x, plus.getY() + 17), base, 0xffdddddd);
        }
        g.disableScissor();
    }

    private static Component t(String key,Object... args) { return Component.translatable("endless.home."+key,args); }

    private static Component roomName(HomePlan.Product product) {
        return UiText.data(product.id().toLanguageKey("endless.home.room"),product.name());
    }

    private static void line(GuiGraphicsExtractor g, Vector2f a, Vector2f b, int color) {
        float dx = b.x - a.x, dy = b.y - a.y;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(a.x, a.y);
        pose.rotate((float) Math.atan2(dy, dx));
        g.fill(0, 0, Math.max(1, Math.round((float) Math.hypot(dx, dy))), 1, color);
        pose.popMatrix();
    }

    private static void rotationIcon(GuiGraphicsExtractor g, int cx, int cy, boolean clockwise, int ink) {
        // Reflect the pixel strokes without flipping the face of the GUI quad.
        int direction = clockwise ? 1 : -1;
        for (int[] run : ROTATION_STROKES) {
            int x1 = cx + direction * run[0], x2 = cx + direction * run[2];
            g.fill(Math.min(x1, x2), cy + run[1], Math.max(x1, x2), cy + run[3], ink);
        }
    }

    private static final int[][] ROTATION_STROKES = {
            {-5,-2,-3,3}, {-4,-3,-2,-1}, {-3,-4,3,-2}, {2,-3,4,-1}, {3,-2,5,2},
            {0,-1,1,1}, {1,0,2,2}, {2,1,3,3}, {3,2,4,4}, {4,1,5,3}, {5,0,6,2}, {6,-1,7,1}
    };

    @Override public void extractBackground(GuiGraphicsExtractor g) {
        super.extractBackground(g);
        ExpeditionUi.frame(g,left-5,1,right-left+10,height-2);
        if (stage != Stage.CATALOG) ExpeditionUi.inset(g,left,top,right-left,bottom-top,0xff242424);
        Component heading = switch (stage) {
            case ESTATE -> title;
            case CATALOG -> t("catalog");
            case DRAFT -> t("draft",roomName(draft),rotation*90);
        };
        String wallet = Long.toString(view.balance());
        int bx = right - 29 - font.width(wallet);
        ExpeditionUi.title(g,font,heading,left+30,bx-28,16,ExpeditionUi.INK);
        g.item(EMERALD,bx-19,7);
        g.text(font,wallet,bx,11,ExpeditionUi.INK,false);
        if (stage == Stage.CATALOG) {
            int pages = Math.max(1, (products.size() + pageSize - 1) / pageSize);
            String label = (page+1)+" / "+pages;
            g.text(font,label,(width-font.width(label))/2,footer+6,ExpeditionUi.INK,false);
        } else {
            drawScene(g);
        }
        if (noticeHeight > 0) {
            g.textRenderer().acceptScrollingWithDefaultCenter(UiText.literal(view.notice()).copy().withColor(ExpeditionUi.ERROR),
                    left+4,right-4,bottom+2,footer-5);
        }
    }

    @Override boolean handleClick(MouseButtonEvent event, boolean doubleClick) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if (super.handleClick(event, doubleClick)) {
            // A card or an anchor may have rebuilt the scene during the click.
            if (!children().contains(getFocused())) clearFocus();
            return true;
        }
        if (stage != Stage.CATALOG && insideScene(x, y)
                && (button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_RIGHT)) {
            dragging = true;
            return true;
        }
        return false;
    }
    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) return super.mouseDragged(event, dx, dy);
        yaw += (float) dx * .8f;
        pitch = Math.clamp(pitch + (float) dy * .5f, 15, 68);
        return true;
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (!dragging) return super.mouseReleased(event);
        dragging = false;
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double sx, double sy) {
        if (pending || !insideScene(x,y) || sy == 0) return super.mouseScrolled(x,y,sx,sy);
        if (stage == Stage.CATALOG) {
            if ((sy>0 && page>0) || (sy<0 && (page+1)*pageSize<products.size())) changePage(sy>0 ? -1 : 1);
            return true;
        }
        adjustZoom(sy);
        return true;
    }
    @Override boolean handleKey(KeyEvent event) {
        int key = event.key();
        if (!pending && stage == Stage.CATALOG && (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_PAGEDOWN)) {
            changePage(key == InputConstants.KEY_PAGEUP ? -1 : 1);
            return true;
        }
        if (stage != Stage.ESTATE || pending) return super.handleKey(event);
        switch (key) {
            case InputConstants.KEY_A -> pan(-1, 0);
            case InputConstants.KEY_D -> pan(1, 0);
            case InputConstants.KEY_W -> pan(0, -1);
            case InputConstants.KEY_S -> pan(0, 1);
            default -> { return super.handleKey(event); }
        }
        return true;
    }
    @Override public void onClose() {
        if (pending || returning) return;
        switch (stage) {
            case DRAFT -> { draft = null; stage = Stage.CATALOG; rotation = 0; rebuildWidgets(); }
            case CATALOG -> overview();
            case ESTATE -> {
                if (Minecraft.getInstance().getConnection() == null) { super.onClose(); return; }
                returning = true;
                ClientPacketDistributor.sendToServer(new HomePlan.Action(view.id(), HomePlan.BACK, 0,0,0,HomeTemplates.STARTER));
            }
        }
    }
    @Override public void removed() {
        dragging = false;
        if (!returning && Minecraft.getInstance().getConnection() != null) {
            ClientPacketDistributor.sendToServer(new HomePlan.Action(view.id(), HomePlan.CLOSE, 0, 0, 0, HomeTemplates.STARTER));
        }
        HomePlanModels.clear(view.id());
        super.removed();
    }
    @Override boolean waiting() { return pending || returning; }

    private final class Control extends AbstractButton {
        final Kind kind;
        final Runnable click;
        int viewport;
        HomePlan.Product product;
        HomePlan.Spot spot;
        float anchorX, anchorZ;

        String glyph;
        Control(Component label, int x, int y, int w, int h, Kind kind, Runnable click) {
            super(x, y, w, h, label);
            this.kind = kind;
            this.click = click;
        }
        @Override public void onPress(InputWithModifiers input) {
            if (active && !pending && !returning) click.run();
        }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
        @Override protected void extractContents(GuiGraphicsExtractor g) {
            int x=getX(), y=getY(), w=getWidth(), h=getHeight();
            boolean hover=isHighlighted()&&active;
            extractDefaultSprite(g);
            if(kind==Kind.ANCHOR) {
                int ink = TEXT;
                g.fill(x+w/2-4,y+h/2-1,x+w/2+5,y+h/2+2,ink);
                g.fill(x+w/2-1,y+h/2-4,x+w/2+2,y+h/2+5,ink);
                return;
            }
            if(kind==Kind.CARD) {
                ExpeditionUi.inset(g,x+3,y+3,w-6,h-22,hover ? 0xff444444 : 0xff242424);
                int caption=y+h-18;
                var model=HomePlanModels.template(view.id(),product.id());
                if(model!=null){
                    int areaH=Math.max(1,caption-y-7);
                    var shape = new HomeSceneRenderer.Camera(0, 0, 1, 140, 32);
                    float midY = (model.minY() + model.maxY()) * .5f - model.floorY() - 1;
                    float blockHeight = model.maxY() - model.minY();
                    float projectedH = 12f + Math.abs(shape.project(0, blockHeight, 0).y);
                    float scale = Math.min((w - 10) / 24f, (areaH - 4) / projectedH);
                    float cy = y + 4 + areaH * .5f - scale * shape.project(0, midY, 0).y;
                    g.enableScissor(x+4,y+4,x+w-4,caption-2);
                    HomeSceneRenderer.draw(g,viewport,new HomeSceneRenderer.Camera(x+w*.5f,cy,scale,140,32),
                            List.of(new HomeSceneRenderer.Tile(0,0,0,model)));
                    g.disableScissor();
                }
                String amount=product.stock()>0?t("owned").getString():Integer.toString(product.price());
                int priceX=x+w-font.width(amount)-5;
                if(product.stock()==0)g.item(EMERALD,priceX-17,caption+1);
                int maxWidth=Math.max(8,priceX-x-(product.stock()==0?24:10));
                g.text(font,font.plainSubstrByWidth(getMessage().getString(),maxWidth),x+5,caption+5,TEXT,false);
                boolean affordable = product.stock()>0 || view.balance()>=product.price();
                g.text(font,amount,priceX,caption+5,affordable ? TEXT : 0xffff7777,false);
                return;
            }
            int ink = active && !pending ? TEXT : ExpeditionUi.DIM;
            if (getY()<top && ("←".equals(glyph) || "×".equals(glyph))) {
                ExpeditionUi.navigation(g,x+w/2,y+h/2,"←".equals(glyph),ink);
                return;
            }
            if ("↶".equals(glyph) || "↷".equals(glyph)) {
                rotationIcon(g, x + w / 2, y + h / 2, "↷".equals(glyph), ink);
            } else {
                var caption = glyph == null ? getMessage() : Component.literal(glyph);
                if (font.width(caption) > w-4)
                    g.textRenderer().acceptScrollingWithDefaultCenter(caption.copy().withColor(ink),x+2,x+w-2,y,y+h);
                else g.text(font,caption,x+(w-font.width(caption))/2,y+(h-8)/2,ink,false);
            }
        }
    }
}
