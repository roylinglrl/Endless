package dev.endless.player;

import dev.endless.player.StaffSpells.Skill;
import dev.endless.player.StaffSpells.Target;
import dev.endless.run.RunStore;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class SpellCasting {
    public static final int CHANNEL_TICKS = 24;
    private static final double CONE = Math.cos(Math.toRadians(20));
    private static final Map<ServerPlayer, Integer> modifiers = new WeakHashMap<>();
    private SpellCasting() {}

    public record Input(int delta, int keys) implements CustomPacketPayload {
        static final Type<Input> TYPE = new Type<>(Identifier.parse("endless:spell_input"));
        @Override public Type<Input> type() { return TYPE; }
    }
    static void register(IEventBus bus) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToServer(Input.TYPE,
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Input::delta, ByteBufCodecs.VAR_INT, Input::keys, Input::new),
                (packet, context) -> {
                    if (!(context.player() instanceof ServerPlayer p)) return;
                    modifiers.put(p, packet.keys & 3);
                    if (packet.delta == 0 || !p.isAlive() || p.isSpectator() || p.containerMenu != p.inventoryMenu) return;
                    if (Math.abs(packet.delta) != 1 || StaffSpells.list(p.getMainHandItem()).size() < 2) return;
                    if (p.isUsingItem() && isChannel(p.getUseItem())) p.stopUsingItem();
                    StaffSpells.cycle(p.getMainHandItem(), packet.delta);
                }));
    }

    private static boolean allowed(ServerPlayer player) {
        var run = RunRelics.run(player);
        return run == null ? Arcana.canPractice(player) : Arcana.inRun(player)
                && (!run.mode().equals("weapon") || "staff".equals(run.weaponFamily()));
    }
    private static String cooldown(Skill skill) { return "spell_ready." + skill.key; }

    static InteractionResult use(ServerPlayer player, InteractionHand hand) {
        if (!allowed(player)) return InteractionResult.PASS;
        var stack = player.getItemInHand(hand);
        var skill = StaffSpells.selected(stack);
        if (skill == null || player.isUsingItem()) return InteractionResult.FAIL;
        var spell = Arcana.definition(player, skill);
        if (spell == null) return InteractionResult.FAIL;
        var run = RunRelics.run(player);
        var book = Arcana.spellState(player, run == null);
        long now = player.level().getGameTime();
        if (book.getLongOr(cooldown(skill), 0L) > now) return InteractionResult.FAIL;
        if (skill == Skill.STONE) {
            if (Mana.available(book, now) < Mana.cost(run, spell.cost())) return InteractionResult.FAIL;
            if (player.containerMenu != player.inventoryMenu) return InteractionResult.FAIL;
            // Start after validation. The vanilla use flag keeps both hands and remote players in sync.
            player.startUsingItem(hand);
            return player.isUsingItem() ? InteractionResult.CONSUME : InteractionResult.FAIL;
        }
        return cast(player, stack, skill, spell) ? InteractionResult.SUCCESS_SERVER : InteractionResult.FAIL;
    }

    public static boolean isChannel(ItemStack stack) {
        return StaffSpells.selected(stack) == Skill.STONE;
    }

    static void completeChannel(ServerPlayer player, ItemStack stack) {
        if (!player.isUsingItem() || player.getUseItemRemainingTicks() > 0 || !isChannel(stack)
                || player.getItemInHand(player.getUsedItemHand()) != stack || !allowed(player)
                || player.containerMenu != player.inventoryMenu) return;
        var spell = Arcana.definition(player, Skill.STONE);
        if (spell != null) cast(player, stack, Skill.STONE, spell);
    }

    private static boolean cast(ServerPlayer p, ItemStack source, Skill skill, Arcana.Spell spell) {
        var run = RunRelics.run(p);
        var state = Arcana.spellState(p, run == null);
        long now = p.level().getGameTime();
        if (state.getLongOr(cooldown(skill), 0L) > now) return false;
        var target = select(p, skill.target, spell.range());
        if (skill.target != Target.FREE && target == null) return false;
        int charge = skill == Skill.RADIANCE && StormState.charge(p) >= 3 ? 3 : 0;
        if (!Mana.cast(p, run, state, charge == 0 ? spell.cost() : 0, () -> switch (skill) {
            case SPARK, FIREBALL, VINES -> SpellFlight.launch(p, skill, spell);
            case STONE -> p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0));
            case DASH -> target.addEffect(new MobEffectInstance(MobEffects.SPEED, 600, 0));
            case RADIANCE -> {
                double base = RolledGear.weaponDamage(source);
                if (base <= 0) base = spell.power() + p.getRandom().nextFloat() * 3;
                yield ChainLightning.castSpell(p, target, base + GemAttackDamage.weaponAndArmor(source,p),
                        ChainLightning.snapshot(p, source), charge);
            }
            case LIGHTNING -> target.hurtServer(p.level(), p.damageSources().source(DamageTypes.LIGHTNING_BOLT,p,p),
                    Arcana.weaponDamage(source, 5, GemAttackDamage.weaponAndArmor(source,p)) * spell.power());
        })) return false;
        if (target instanceof Mob mob) Arcana.trail(p, mob, spell.range(), ParticleTypes.ELECTRIC_SPARK);
        if (spell.cooldown() > 0) state.putLong(cooldown(skill), now + spell.cooldown());
        if (StaffSpells.scroll(source) != null) source.shrink(1);
        if (skill != Skill.RADIANCE)
            p.level().playSound(null,p.blockPosition(),SoundEvents.ILLUSIONER_CAST_SPELL,SoundSource.PLAYERS,.45f,1.35f);
        return true;
    }

    private static boolean ally(ServerPlayer p, LivingEntity entity, RunStore.Run run) {
        if (!(entity instanceof ServerPlayer other) || other.isSpectator()) return false;
        return run != null ? run.members().contains(other.getUUID())
                : p.isAlliedTo(other) || p.getTeam() == null && other.getTeam() == null;
    }

    // Hints and actual casts resolve independently, with the same server-side visibility and party checks.
    static LivingEntity select(ServerPlayer p, Target mode, double range) {
        if (mode == Target.FREE) return null;
        int keys = modifiers.getOrDefault(p, 0);
        boolean ctrl = (keys & 1) != 0;
        if (mode == Target.SELF || mode == Target.ALLY_OR_SELF && ctrl || mode == Target.ANY && keys == 3) return p;
        boolean friendly = mode == Target.ALLY_OR_SELF || mode == Target.ANY && ctrl;
        var eye = p.getEyePosition();
        var look = p.getLookAngle();
        var run = RunRelics.run(p);
        LivingEntity best = null;
        double bestCos = CONE, nearest = Double.MAX_VALUE;
        for (var candidate : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(range))) {
            if (candidate == p || !candidate.isAlive() || candidate.isSpectator() || candidate.isInvisibleTo(p)) continue;
            if (friendly ? !ally(p, candidate, run) : !ChainLightning.enemy(p, candidate)) continue;
            var delta = candidate.getBoundingBox().getCenter().subtract(eye);
            double distance = delta.lengthSqr();
            if (distance > range * range || distance < 1e-8) continue;
            double cosine = delta.dot(look) / Math.sqrt(distance);
            // A direct hit on a tall or close entity takes precedence over its center angle.
            if (candidate.getBoundingBox().clip(eye, eye.add(look.scale(range))).isPresent()) cosine = 1;
            if (cosine < bestCos || cosine == bestCos && distance >= nearest || !p.hasLineOfSight(candidate)) continue;
            bestCos = cosine;
            nearest = distance;
            best = candidate;
        }
        return best == null && mode == Target.ANY ? p : best;
    }

    static boolean tick(ServerPlayer p) {
        if (p.isUsingItem() && isChannel(p.getUseItem())) {
            if (!allowed(p) || p.containerMenu != p.inventoryMenu) p.stopUsingItem();
            else if (p.getUseItemRemainingTicks() % 3 == 0) {
                double t = p.getTicksUsingItem() / (double)CHANNEL_TICKS;
                for (int side : new int[]{-1, 1}) {
                    double angle = t * Math.PI * 2;
                    p.level().sendParticles(ParticleTypes.ENCHANT, p.getX()+side*.6*Math.cos(angle),
                            p.getY()+.2+1.1*t, p.getZ()+side*.6*Math.sin(angle), 2,.05,.05,.05,.01);
                }
            }
        }
        var skill = StaffSpells.selected(p.getMainHandItem());
        if (skill == null) skill = StaffSpells.scroll(p.getOffhandItem());
        int hint = 0;
        long ready = 0;
        if (skill != null && allowed(p)) {
            ready = Arcana.spellState(p, RunRelics.run(p) == null).getLongOr(cooldown(skill), 0L);
            if (skill.target != Target.FREE && skill.target != Target.SELF) {
                var spell = Arcana.definition(p, skill);
                if (spell != null) {
                    var target = select(p, skill.target, spell.range());
                    if (target != null && target != p) hint = target instanceof ServerPlayer ? -target.getId() : target.getId();
                }
            }
        }
        if (p.getData(Mana.TARGET) != hint) p.setData(Mana.TARGET, hint);
        if (p.getData(Mana.READY) != ready) p.setData(Mana.READY, ready);
        return skill != null;
    }
}
