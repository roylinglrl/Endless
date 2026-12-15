package dev.combatoverhaul;

import net.minecraft.world.entity.player.Player;

/** Snapshot at attack start, including rolled attributes and active attack-speed modifiers. */
public record SwingTiming(double period, int contact) {
    public static final float SWORD_CONTACT = .24f;

    public static SwingTiming of(Player player) {
        double period = Math.clamp((double)player.getCurrentItemAttackStrengthDelay(), 1, Integer.MAX_VALUE / 4);
        int contact = Math.clamp(Math.round(period * .32), 1, 5);
        return new SwingTiming(period, contact);
    }

    public int animationTicks() { return (int)Math.round(period); }
    public int chainWindow() { return (int)Math.ceil(period) + Math.clamp((int)Math.ceil(period * .5), 4, 9); }

    public float swordProgress(float elapsed) {
        if (period <= 1) return Math.clamp(elapsed, 0f, 1f);
        if (elapsed <= contact) return SWORD_CONTACT * Math.clamp(elapsed / contact, 0f, 1f);
        return SWORD_CONTACT + (1f - SWORD_CONTACT) * (float)Math.clamp((elapsed - contact) / (period - contact), 0, 1);
    }
}
