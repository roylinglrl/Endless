package dev.combatoverhaul.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.combatoverhaul.WeaponFamily;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.StrictJsonParser;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;

@EventBusSubscriber(modid = "combat_overhaul", value = Dist.CLIENT)
public record WeaponMotion(List<Frame> frames, Optional<Vec3> edgeAnchor, boolean gripPivot) {
    public enum Curve implements StringRepresentable {
        SMOOTH, LINEAR, ACCELERATE, BRAKE, FLOW;

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

        float sample(float t) {
            return switch (this) {
                case LINEAR, FLOW -> t;
                case ACCELERATE -> t * t;
                case BRAKE -> 1 - (1 - t) * (1 - t);
                case SMOOTH -> t * t * (3 - 2 * t);
            };
        }
    }

    public record Frame(float time, Vec3 position, Vec3 rotation, float scale, Curve curve) {
        static final Codec<Frame> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.floatRange(0,1).fieldOf("time").forGetter(Frame::time),
                Vec3.CODEC.fieldOf("position").forGetter(Frame::position),
                Vec3.CODEC.fieldOf("rotation").forGetter(Frame::rotation),
                Codec.floatRange(.3f,2).optionalFieldOf("scale",1f).forGetter(Frame::scale),
                StringRepresentable.fromEnum(Curve::values).optionalFieldOf("curve", Curve.SMOOTH).forGetter(Frame::curve)
        ).apply(i, Frame::new));

        Frame blend(Frame next, float t) {
            return new Frame(0, position.lerp(next.position, t), rotation.lerp(next.rotation, t),
                    scale + (next.scale - scale) * t, Curve.LINEAR);
        }
    }

    private record MotionFile(List<List<Frame>> attacks, Optional<Vec3> edgeAnchor, boolean gripPivot) {
        static final Codec<MotionFile> CODEC = RecordCodecBuilder.create(i -> i.group(
                Frame.CODEC.listOf().listOf().fieldOf("attacks").forGetter(MotionFile::attacks),
                Vec3.CODEC.optionalFieldOf("edge_anchor").forGetter(MotionFile::edgeAnchor),
                Codec.BOOL.optionalFieldOf("grip_pivot", false).forGetter(MotionFile::gripPivot)
        ).apply(i, MotionFile::new));
    }
    private static Map<WeaponFamily,List<WeaponMotion>> loaded = Map.of();

    public WeaponMotion {
        if (gripPivot && edgeAnchor.isPresent()) throw new IllegalArgumentException("Only one animation pivot is allowed");
        frames = List.copyOf(frames);
        if (frames.size() < 3 || frames.getFirst().time != 0 || frames.getLast().time != 1) {
            throw new IllegalArgumentException("Expected frames from 0 to 1");
        }
        for (int i = 1; i < frames.size(); i++) {
            if (frames.get(i).time <= frames.get(i - 1).time)
                throw new IllegalArgumentException("Keyframes must be in time order");
        }
    }

    @SubscribeEvent public static void register(AddClientReloadListenersEvent event) {
        event.addListener(Identifier.parse("combat_overhaul:weapon_motions"), (ResourceManagerReloadListener) WeaponMotion::reload);
    }

    private static void reload(ResourceManager resources) {
        var result = new EnumMap<WeaponFamily,List<WeaponMotion>>(WeaponFamily.class);
        for (var family : WeaponFamily.values()) {
            var file = Identifier.parse("combat_overhaul:weapon_animations/"+family.name().toLowerCase(Locale.ROOT)+".json");
            for (var resource : resources.getResourceStack(file).reversed()) {
                try (var reader = resource.openAsReader()) {
                    var data = MotionFile.CODEC.parse(JsonOps.INSTANCE, StrictJsonParser.parse(reader)).getOrThrow();
                    if (data.attacks.isEmpty()) throw new IllegalArgumentException("Empty attack set");
                    result.put(family, data.attacks.stream().map(frames -> new WeaponMotion(frames, data.edgeAnchor, data.gripPivot)).toList());
                    break;
                } catch (Exception ex) {
                    LogUtils.getLogger().warn("Invalid animation {} from {}",file,resource.sourcePackId(),ex);
                }
            }
        }
        loaded = Map.copyOf(result);
    }

    static List<WeaponMotion> forFamily(WeaponFamily family) { return loaded.getOrDefault(family,List.of()); }

    public static boolean usesGrip(WeaponFamily family) {
        var motions = forFamily(family);
        return !motions.isEmpty() && motions.getFirst().gripPivot;
    }

    boolean cameraSpace() { return gripPivot || edgeAnchor.isPresent(); }

    Frame sample(float progress, Frame entry) {
        if (entry != null && gripPivot) {
            Frame authored = sample(progress, null);
            float t = Math.clamp(progress / .20f, 0f, 1f);
            float weight = 1f - t*t*(3f-2f*t);
            Frame first = frames.getFirst();
            return new Frame(authored.time, authored.position.add(entry.position.subtract(first.position).scale(weight)),
                    authored.rotation.add(entry.rotation.subtract(first.rotation).scale(weight)),
                    authored.scale + (entry.scale - first.scale)*weight, authored.curve);
        }
        float time = Math.clamp(progress, 0f, 1f);
        for (int i = 1; i < frames.size(); i++) {
            Frame next = frames.get(i);
            if (time > next.time) continue;
            Frame previous = frames.get(i - 1);
            float t = (time - previous.time) / (next.time - previous.time);
            Frame start = i == 1 && entry != null ? entry : previous;
            if (next.curve != Curve.FLOW) return start.blend(next, next.curve.sample(t));
            Frame before = i == 1 ? start : i == 2 && entry != null ? entry : frames.get(i - 2);
            Frame after = i + 1 == frames.size() ? next : frames.get(i + 1);
            double span = next.time - previous.time;
            double lead = previous.time - before.time, tail = after.time - next.time;
            return new Frame(time, arc(before.position, start.position, next.position, after.position, lead, span, tail, t),
                    arc(before.rotation, start.rotation, next.rotation, after.rotation, lead, span, tail, t),
                    start.scale + (next.scale - start.scale) * t, Curve.FLOW);
        }
        return frames.getLast();
    }

    // Monotone cubic tangents let the blade carry speed across intermediate poses and
    // stop only on an actual reversal. Unevenly spaced contact keys cannot overshoot.
    private static Vec3 arc(Vec3 a, Vec3 b, Vec3 c, Vec3 d, double lead, double span, double tail, double t) {
        return new Vec3(arc(a.x, b.x, c.x, d.x, lead, span, tail, t),
                arc(a.y, b.y, c.y, d.y, lead, span, tail, t), arc(a.z, b.z, c.z, d.z, lead, span, tail, t));
    }

    private static double arc(double a, double b, double c, double d, double lead, double span, double tail, double t) {
        double slope = (c - b) / span;
        double into = lead > 0 ? tangent((b - a) / lead, slope) : 0;
        double out = tail > 0 ? tangent(slope, (d - c) / tail) : 0;
        double u = 1 - t;
        return b + (c - b) * t * t * (3 - 2 * t) + span * t * u * (u * into - t * out);
    }

    private static double tangent(double before, double after) {
        return before * after <= 0 ? 0 : 2 * before * after / (before + after);
    }

    void draw(PoseStack stack, Frame frame, int hand) {
        // The renderer resolves grip pivots against the equipped item's baked model.
        if (cameraSpace()) stack.translate(-hand * .56f, .52f, .72f);
        else stack.translate(hand * -.05f, .045f, -.06f);
        stack.translate(hand * frame.position.x, frame.position.y, frame.position.z);
        stack.rotateDegrees(Axis.YP, hand * (float)frame.rotation.y);
        stack.rotateDegrees(Axis.XP, (float)frame.rotation.x);
        stack.rotateDegrees(Axis.ZP, hand * (float)frame.rotation.z);
        stack.scale(frame.scale, frame.scale, frame.scale);
        if (edgeAnchor.isPresent()) {
            var edge = edgeAnchor.get();
            stack.translate(-hand * edge.x, -edge.y, -edge.z);
        }
    }
}
