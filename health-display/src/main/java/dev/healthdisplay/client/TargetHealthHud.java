package dev.healthdisplay.client;

import dev.healthdisplay.HealthDisplayConfig;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.entity.PartEntity;

@EventBusSubscriber(modid = "health_display", value = Dist.CLIENT)
public final class TargetHealthHud {
    private static final Identifier LAYER = Identifier.parse("health_display:target");
    private static final Identifier HEART = Identifier.withDefaultNamespace("hud/heart/full");
    private static final Identifier BAR = Identifier.withDefaultNamespace("boss_bar/red_background");
    private static final Identifier FILL = Identifier.withDefaultNamespace("boss_bar/red_progress");
    private static final int LEFT = 6;
    private static final int WIDTH = 136, MAX_WIDTH = 178;
    private static final DecimalFormat LARGE = new DecimalFormat("0.##E0", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static int targetId = -1;
    private static float trail;
    private static double lastTime;
    private static final DecimalFormat HEALTH = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static int bossBarBottom;

    @SubscribeEvent
    public static void register(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY, LAYER, TargetHealthHud::draw);
    }

    @SubscribeEvent
    public static void reserveBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        if (event.getX() < LEFT + MAX_WIDTH + 3) bossBarBottom = Math.max(bossBarBottom, event.getY() + 10);
    }

    static LivingEntity pick(Entity camera, Player viewer, double distance, float partialTick) {
        var from = camera.getEyePosition(partialTick);
        var to = from.add(camera.getViewVector(partialTick).scale(distance));
        var clip = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, camera);
        var end = camera.level().clipIncludingBorder(clip).getLocation();
        var hit = ProjectileUtil.getEntityHitResult(camera, from, end, new AABB(from, end).inflate(1),
                e -> e != viewer && e.isPickable() && !e.isSpectator() && !e.isInvisibleTo(viewer), from.distanceToSqr(end));
        if (hit == null) return null;
        var entity = hit.getEntity() instanceof PartEntity<?> part ? part.getParent() : hit.getEntity();
        return entity instanceof LivingEntity target && target.isAlive() && !target.isInvisibleTo(viewer) ? target : null;
    }

    private static void draw(GuiGraphicsExtractor graphics) {
        int top = Math.max(6, bossBarBottom);
        bossBarBottom = 0;
        var mc = Minecraft.getInstance();
        var camera = mc.getCameraEntity();
        if (mc.player == null || camera == null || mc.gui.hud.isHidden() || mc.gui.screen() != null) return;
        var target = pick(camera, mc.player, HealthDisplayConfig.maxDistance(), graphics.deltaTracker().getGameTimeDeltaPartialTick(false));
        if (target == null) { targetId = -1; return; }

        float max = target.getMaxHealth();
        float hp = Math.clamp(target.getHealth(), 0f, max);
        var format = max >= 1_000_000 ? LARGE : HEALTH;
        String value = format.format(hp) + " / " + format.format(max);
        var font = mc.font;
        int labelX = LEFT + 15;
        FormattedText name = target.getDisplayName();
        int width = Math.clamp(25+font.width(name)+font.width(format.format(max)+" / "+format.format(max)),WIDTH,MAX_WIDTH);
        int right = LEFT + width - 4;
        int valueX = right - font.width(value);
        int nameSpace = Math.max(0, valueX - labelX - 5);
        if (font.width(name) > nameSpace) {
            name = FormattedText.composite(font.substrByWidth(name, Math.max(0, nameSpace - font.width("…"))), FormattedText.of("…"));
        }
        int barLeft = LEFT + 4;
        int barY = top + 16;
        float health = max>0 ? hp/max : 0;
        double now = target.level().getGameTime()+graphics.deltaTracker().getGameTimeDeltaPartialTick(false);
        double dt = now-lastTime;
        if (targetId != target.getId() || dt < 0 || dt > 3) trail = health;
        else trail = Math.max(health,trail-(float)dt*.042f);
        lastTime = now;
        targetId = target.getId();
        int filled = Math.max(hp>0 ? 1 : 0,Math.round((right-barLeft)*health));
        int behind = Math.round((right-barLeft)*trail);
        graphics.fill(LEFT,top,LEFT+width,barY+8,0x80000000);
        graphics.blitSprite(GuiPipeline.TEXTURED,HEART,LEFT+4,top+4,9,9);
        graphics.text(font,Language.getInstance().getVisualOrder(name),labelX,top+4,0xffffffff);
        graphics.text(font,value,valueX,top+4,0xffffffff);
        graphics.blitSprite(GuiPipeline.TEXTURED,BAR,barLeft,barY,right-barLeft,5);
        if (behind>filled) graphics.fill(barLeft+filled,barY+1,barLeft+behind,barY+4,0x90ffffff);
        if (filled>0) {
            graphics.enableScissor(barLeft,barY,barLeft+filled,barY+5);
            graphics.blitSprite(GuiPipeline.TEXTURED,FILL,barLeft,barY,right-barLeft,5);
            graphics.disableScissor();
        }
    }

    private TargetHealthHud() {}
}
