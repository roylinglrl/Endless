package dev.healthdisplay.client;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

@EventBusSubscriber(modid = "health_display", value = Dist.CLIENT)
public final class DamageNumbers {
    private static final int LIFETIME = 22;
    private static final int MAX_VISIBLE = 96;
    private static final int LANES = 9;
    private static final DecimalFormat FORMAT = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static final DecimalFormat LARGE = new DecimalFormat("0.##E0", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static final Deque<Hit> hits = new ArrayDeque<>();
    private static final Int2IntOpenHashMap widest = new Int2IntOpenHashMap();
    private static final int[] labelX = new int[MAX_VISIBLE], labelY = new int[MAX_VISIBLE], labelEnd = new int[MAX_VISIBLE];
    private static ClientLevel level;
    private static long tick;

    private record Hit(int target, Vec3 position, String text, int width, int rgb, long start, int lane) {}

    private DamageNumbers() {}

    @SubscribeEvent
    public static void register(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, Identifier.parse("health_display:damage_numbers"), DamageNumbers::draw);
    }

    public static void show(int entityId, double x, double y, double z, float amount, int rgb) {
        var mc = Minecraft.getInstance();
        updateLevel(mc.level);
        if (level == null || !Float.isFinite(amount) || amount <= 0) return;
        if (hits.size() >= MAX_VISIBLE) hits.removeFirst();
        int occupied = 0;
        Hit oldest = null;
        for (var hit : hits) {
            if (hit.target == entityId) {
                if (oldest == null) oldest = hit;
                occupied |= 1 << hit.lane;
            }
        }
        int lane = Integer.numberOfTrailingZeros(~occupied);
        if (lane >= LANES && oldest != null) {
            hits.remove(oldest);
            lane = oldest.lane;
        }
        var format = amount >= 100_000_000 ? LARGE : FORMAT;
        String value = amount < 0.01f ? "<0.01" : format.format(amount);
        hits.addLast(new Hit(entityId, new Vec3(x, y, z), value, mc.font.width(value), rgb & 0xFFFFFF, tick, lane));
    }

    private static void updateLevel(ClientLevel current) {
        if (level != current) {
            level = current;
            hits.clear();
            tick = 0;
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        updateLevel(mc.level);
        if (level == null || mc.isPaused() || !level.tickRateManager().runsNormally()) return;
        tick++;
        while (!hits.isEmpty() && tick - hits.getFirst().start >= LIFETIME) hits.removeFirst();
    }

    private static void draw(GuiGraphicsExtractor graphics) {
        var mc = Minecraft.getInstance();
        if (hits.isEmpty() || level != mc.level || mc.player == null || mc.gui.hud.isHidden() || mc.gui.screen() != null) return;
        var camera = mc.gameRenderer.mainCamera();
        var cameraPos = camera.position();
        var forward = new Vec3(camera.forwardVector());
        float partial = graphics.deltaTracker().getGameTimeDeltaPartialTick(false);
        int labels = 0;
        widest.clear();
        for (var hit : hits) widest.put(hit.target, Math.max(widest.get(hit.target), hit.width));
        for (var hit : hits) {
            if (hit.position.subtract(cameraPos).dot(forward) <= 0.05) continue;
            var screen = mc.gameRenderer.projectPointToScreen(hit.position);
            if (Math.abs(screen.x) > 1 || Math.abs(screen.y) > 1) continue;
            if (level.clip(new ClipContext(cameraPos, hit.position, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player))
                    .getType() != HitResult.Type.MISS) continue;
            float t = Math.min(1, (tick - hit.start + partial) / LIFETIME);
            int alpha = Math.round(255 * Math.min(1, (1 - t) / 0.32f));
            int side = switch (hit.lane % 3) { case 1 -> -1; case 2 -> 1; default -> 0; };
            int width = hit.width;
            float spread = Math.max(22, (widest.get(hit.target) + width) * 0.5f + 7) + 4 * t;
            float rise = 4 + 13 * t + 42 * t * (1 - t) + (hit.lane / 3) * 14;
            int x = (int)Math.round((screen.x + 1) * 0.5 * graphics.guiWidth() + side * spread - width * 0.5);
            int y = (int)Math.round((1 - screen.y) * 0.5 * graphics.guiHeight() - rise - mc.font.lineHeight);
            // Different enemies can project onto the same pixels during a chain hit.
            x = Math.clamp(x,2,Math.max(2,graphics.guiWidth()-width-2));
            int lineHeight = mc.font.lineHeight+3;
            y = Math.clamp(y,2,Math.max(2,graphics.guiHeight()-lineHeight));
            for (int attempt=0;attempt<3;attempt++) {
                int next = y;
                for (int i=0;i<labels;i++) {
                    if (labelEnd[i]+3 > x && x+width+3 > labelX[i] && Math.abs(labelY[i]-y)<lineHeight)
                        next = Math.min(next,labelY[i]-lineHeight);
                }
                if (next==y || next<2) break;
                y = next;
            }
            labelX[labels] = x;
            labelEnd[labels] = x+width;
            labelY[labels++] = y;
            outlined(graphics, mc.font, hit.text, x, y, hit.rgb, alpha);
        }
    }

    private static void outlined(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int rgb, int alpha) {
        int edge = (alpha << 24) | 0x19131B;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dy != 0) graphics.text(font, text, x + dx, y + dy, edge, false);
            }
        }
        graphics.text(font, text, x, y, (alpha << 24) | rgb, false);
    }
}
