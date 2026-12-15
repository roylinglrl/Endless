package dev.endless.client;

import com.mojang.logging.LogUtils;
import dev.endless.ui.Codex;
import dev.endless.world.Arena;
import dev.endless.world.RoundCricket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One detached client entity per selected page. Never tick its AI or add it to the level. */
final class CodexMobPreview {
    private String key;
    private Mob mob;
    private String health, damage;
    private float yaw;
    private boolean dragging;

    void select(String next) {
        var level = Minecraft.getInstance().level;
        if (next != null && next.equals(key) && (mob == null || mob.level() == level)) return;
        key = next;
        mob = null;
        dragging = false;
        yaw = 32;
        if (next == null || level == null) return;
        var id = Codex.enemyType(next);
        if (id == null) return;
        try {
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(id);
            if (type == null || !(type.create(level, EntitySpawnReason.LOAD) instanceof Mob preview)) return;
            // Same display-only ID as BaseSpawner. The item renderer requests it even for empty slots.
            preview.setId(-1);
            switch (next) {
                case "mob.elite_husk" -> {
                    preview.setItemSlot(EquipmentSlot.CHEST, Items.CHAINMAIL_CHESTPLATE.getDefaultInstance());
                    preview.setItemSlot(EquipmentSlot.MAINHAND, Items.WOODEN_SWORD.getDefaultInstance());
                }
                case "mob.vindicator" -> {
                    preview.setItemSlot(EquipmentSlot.MAINHAND, Items.STONE_AXE.getDefaultInstance());
                    preview.setAggressive(true);
                }
            }
            // Solo base values, before encounter modifiers or equipment bonuses.
            health = switch (next) {
                case "mob.elite_husk" -> Integer.toString(Arena.guardBaseHealth(false, 1));
                case "mob.vindicator" -> Integer.toString(Arena.guardBaseHealth(true, 1));
                default -> number(preview.getMaxHealth());
            };
            var attack = preview.getAttribute(Attributes.ATTACK_DAMAGE);
            damage = attack == null ? "—" : number(attack.getBaseValue());
            mob = preview;
        } catch (RuntimeException ex) {
            unavailable(ex);
        }
    }

    private static String number(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    boolean available() { return mob != null; }
    String health() { return health; }
    String damage() { return damage; }
    boolean dragging() { return dragging; }
    void startDrag() { dragging = true; }
    void rotate(double dx) { yaw = (yaw + (float)dx * 2) % 360; }
    void release() { dragging = false; }

    void draw(GuiGraphicsExtractor g, int x, int y, int width, int height) {
        var client = Minecraft.getInstance();
        if (mob == null || mob.level() != client.level || client.player == null) return;
        try {
            mob.tickCount = client.player.tickCount;
            float partial = g.deltaTracker().getGameTimeDeltaPartialTick(true);
            var renderer = client.getEntityRenderDispatcher().getRenderer(mob);
            if (renderer == null || !(renderer.createRenderState(mob, partial) instanceof LivingEntityRenderState state)) return;
            state.shadowPieces.clear();
            state.outlineColor = 0;
            state.nameTag = null;
            state.bodyRot = 180 + yaw;
            state.yRot = 0;
            state.xRot = 0;

            boolean cricket = mob instanceof RoundCricket;
            float span = Math.max(0.1F, state.boundingBoxWidth);
            float tall = Math.max(0.1F, state.boundingBoxHeight);
            // Antennae, hats, extended legs and raised equipment can exceed the collision box.
            float overhead = cricket ? 0.36F : mob.getMainHandItem().isEmpty() ? 0 : 0.42F;
            if (mob.getType() == EntityTypes.WITCH) overhead = 0.65F;
            float visualWidth = span * (mob.getType() == EntityTypes.CAVE_SPIDER ? 3.1F : 1.8F);
            float visualHeight = tall * 1.1F + span * 0.32F + overhead;
            float size = Math.min((height - 6) / visualHeight, (width - 8) / visualWidth);
            var tilt = new Quaternionf().rotateX(cricket ? -0.22F : -0.10F);
            var rotation = new Quaternionf().rotateZ((float)Math.PI).mul(tilt);
            var offset = new Vector3f(0, (tall + overhead) * 0.5F, 0);
            g.entity(state, size, offset, rotation, tilt, x, y, x + width, y + height);
        } catch (RuntimeException ex) {
            unavailable(ex);
        }
    }

    private void unavailable(RuntimeException ex) {
        LogUtils.getLogger().warn("Unable to preview codex entry {}", key, ex);
        mob = null;
        dragging = false;
    }
}
