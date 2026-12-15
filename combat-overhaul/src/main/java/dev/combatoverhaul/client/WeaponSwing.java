package dev.combatoverhaul.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.combatoverhaul.WeaponFamily;
import dev.combatoverhaul.SwingTiming;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwingAnimationType;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;

public final class WeaponSwing {
    private record Strike(SwingAnimation animation, Item item, WeaponFamily family, int variant, WeaponMotion motion,
                          int tick, SwingTiming timing) {}
    private static Strike pending, playing, activeSword;
    private static WeaponMotion.Frame swordEntry;
    private static boolean impactConfirmed;
    private static float impactStart = -1;

    private WeaponSwing() {}

    public static SwingAnimation prepare(Minecraft game, SwingAnimation original) {
        if (game.player == null || game.gameMode == null || game.hitResult == null || original.type() == SwingAnimationType.NONE)
            return original;
        var stack = game.player.getMainHandItem();
        var family = WeaponFamily.of(stack);
        if (family == null) return original;
        if (game.hitResult instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK
                && game.gameMode.getPlayerMode() != GameType.ADVENTURE) {
            var level = game.player.level();
            if (stack.canDestroyBlock(level.getBlockState(block.getBlockPos()), level, block.getBlockPos(), game.player)) {
                activeSword = null;
                return original;
            }
        }
        var motions = WeaponMotion.forFamily(family);
        if (motions.isEmpty()) return original;
        int now = game.player.tickCount;
        int variant = playing != null && playing.item == stack.getItem() && now >= playing.tick && now-playing.tick < 36
                ? (playing.variant + 1) % motions.size() : 0;
        var timing = SwingTiming.of(game.player);
        if (family == WeaponFamily.SWORD) {
            swordEntry = swordRest(game.player, motions, 0);
            int stage = SwordInput.prepare(game.player);
            variant = (stage - 1) % motions.size();
        }
        var animation = new SwingAnimation(original.type(), timing.animationTicks());
        pending = new Strike(animation, stack.getItem(), family, variant, motions.get(variant), now, timing);
        return animation;
    }

    static void commitSword() {
        activeSword = pending;
        impactConfirmed = false;
        impactStart = -1;
    }

    static void impact() { impactConfirmed = true; }

    private static float impactTime(Strike strike, float elapsed) {
        float period = (float)strike.timing.period();
        if (impactConfirmed) {
            impactConfirmed = false;
            // A late packet must never pull the weapon backwards into contact.
            float contact = strike.timing.contact();
            float latest = strike.variant == 2 ? contact + (period - contact) * .28f : period * .48f;
            if (elapsed < latest) impactStart = Math.max(elapsed, contact);
        }
        if (impactStart < 0 || elapsed < impactStart) return elapsed;
        // The return cut carries through the target. The finishing cut bears
        // against it for a beat, then spends the rest of the same cycle recovering.
        float hold = switch (strike.variant) {
            case 1 -> Math.min(.45f, period * .03f);
            case 2 -> Math.min(2f, period * .16f);
            default -> Math.min(1.2f, period * .07f);
        };
        float release = impactStart + hold;
        if (release >= period) return elapsed;
        if (elapsed <= release) return impactStart;
        return impactStart + (elapsed - release) * (period - impactStart) / (period - release);
    }

    static void correctSword(int stage) {
        if (pending == null || pending.family != WeaponFamily.SWORD) return;
        var motions = WeaponMotion.forFamily(WeaponFamily.SWORD);
        if (motions.isEmpty()) return;
        int index = (stage - 1) % motions.size();
        if (pending.variant != index) {
            pending = new Strike(pending.animation, pending.item, pending.family, index, motions.get(index), pending.tick, pending.timing);
            activeSword = pending;
        }
    }

    public static boolean recovering(LocalPlayer player) {
        if (pending == null || !player.getMainHandItem().is(pending.item)) return false;
        int elapsed=player.tickCount-pending.tick;
        return elapsed >= 0 && elapsed <= Math.max(pending.animation.duration(),player.getCurrentItemAttackStrengthDelay())+2;
    }

    public static boolean draw(PoseStack stack, ItemStack item, LivingEntity.SwingDescription swing, float progress, int hand, float partialTick) {
        var player = Minecraft.getInstance().player;
        if (player != null && activeSword != null && activeSword == pending && item.is(activeSword.item)
                && SwordInput.holding(player)) {
            float elapsed = player.tickCount - activeSword.tick + partialTick;
            if (elapsed >= 0 && elapsed <= activeSword.timing.period()) {
                playing = activeSword;
                var motion = playing.motion;
                float phase = playing.timing.swordProgress(impactTime(playing, elapsed));
                motion.draw(stack, motion.sample(phase, motion.cameraSpace() ? swordEntry : null), hand);
                return true;
            }
            if (swing != null && swing.animation() == activeSword.animation && elapsed > activeSword.timing.period()) {
                guard(stack, WeaponFamily.SWORD, hand, partialTick);
                return true;
            }
        }
        if (swing == null) return false;
        if (pending != null && pending.animation == swing.animation()) playing = pending;
        if (playing == null || playing.animation != swing.animation() || playing.item != item.getItem()) return false;
        var entry = playing.family == WeaponFamily.SWORD && playing.motion.cameraSpace() ? swordEntry : null;
        playing.motion.draw(stack, playing.motion.sample(progress, entry), hand);
        return true;
    }

    private static WeaponMotion.Frame swordRest(LocalPlayer player, java.util.List<WeaponMotion> motions, float partialTick) {
        var neutral = motions.getFirst().frames().getFirst();
        if (player == null || playing == null || playing.family != WeaponFamily.SWORD
                || !SwordInput.holding(player) || !motions.contains(playing.motion)) return neutral;
        float elapsed = player.tickCount - playing.tick + partialTick;
        float duration = (float)playing.timing.period();
        if (elapsed < 0) return neutral;
        if (elapsed < duration) return playing.motion.sample(playing.timing.swordProgress(impactTime(playing,elapsed)), swordEntry);
        float grace = playing.timing.chainWindow() - duration;
        float settle = Math.clamp((elapsed - duration - grace * .45f) / (grace * .55f), 0f, 1f);
        return playing.motion.frames().getLast().blend(neutral, settle * settle * (3 - 2 * settle));
    }

    public static void guard(PoseStack pose, WeaponFamily family, int hand, float partialTick) {
        var motions = WeaponMotion.forFamily(family);
        if (motions.isEmpty() || !motions.getFirst().cameraSpace()) {
            pose.translate(hand * -.05f, .045f, -.06f);
            return;
        }
        var guard = motions.getFirst();
        var frame = family == WeaponFamily.SWORD ? swordRest(Minecraft.getInstance().player, motions, partialTick)
                : guard.frames().getFirst();
        guard.draw(pose, frame, hand);
    }
}
