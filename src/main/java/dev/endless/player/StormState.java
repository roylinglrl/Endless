package dev.endless.player;

import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.*;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid="endless")
public final class StormState {
    private static final DeferredRegister<AttachmentType<?>> DATA = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,"endless");
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT,"endless");
    public static final java.util.function.Supplier<AttachmentType<Integer>> CHARGE = DATA.register("charge",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.intRange(0,10).fieldOf("value"))
                    .sync((owner, viewer) -> owner == viewer, ByteBufCodecs.VAR_INT).build());
    public static final DeferredHolder<MobEffect,MobEffect> PARALYSIS = EFFECTS.register("paralysis", () ->
            new MobEffect(MobEffectCategory.HARMFUL,0x9390ff) {}.addAttributeModifier(Attributes.MOVEMENT_SPEED,
                    Identifier.parse("endless:paralysis"), -.06, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    public static final DeferredHolder<MobEffect,MobEffect> STUN = EFFECTS.register("stun", () ->
            new MobEffect(MobEffectCategory.HARMFUL,0xb4a9ff) {}.addAttributeModifier(Attributes.MOVEMENT_SPEED,
                    Identifier.parse("endless:stun"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    private StormState() {}
    static void register(IEventBus bus) { DATA.register(bus); EFFECTS.register(bus); }
    public static int charge(ServerPlayer p) { return p.getData(CHARGE); }
    static void gain(ServerPlayer p,int amount) {
        if (amount<=0) return;
        int old=charge(p);
        if (old+amount>10 && p.getOffhandItem().is(ArsenalItems.CURRENT_SHIELD.get()))
            shield(p,"overflow",.10,120);
        p.setData(CHARGE,Math.min(10,old+amount));
        combat(p);
    }
    static void spend(ServerPlayer p,int n) { p.setData(CHARGE,Math.max(0,charge(p)-n)); }
    static void combat(ServerPlayer p) { p.getPersistentData().putLong("endless:charge_decay",p.level().getGameTime()+140); }
    static void shield(ServerPlayer p,String id,double fraction,int ticks) {
        p.getPersistentData().putFloat("endless:shield_"+id,(float)(p.getMaxHealth()*fraction));
        p.getPersistentData().putLong("endless:shield_until_"+id,p.level().getGameTime()+ticks);
    }
    static void paralyze(ServerPlayer p, LivingEntity target,int stacks) {
        if (!target.isAlive()) return;
        var old = target.getEffect(PARALYSIS);
        int level = (old==null ? 0 : old.getAmplifier()+1)+stacks;
        if (level>=5) {
            target.removeEffect(PARALYSIS);
            target.addEffect(new MobEffectInstance(STUN,20),p);
            if (target instanceof Mob mob) { mob.getNavigation().stop(); mob.setXxa(0); mob.setZza(0); }
        } else target.addEffect(new MobEffectInstance(PARALYSIS,80,level-1),p);
    }
    @SubscribeEvent public static void noAttack(LivingIncomingDamageEvent event) {
        if (event.getSource().getDirectEntity() instanceof LivingEntity living && living.hasEffect(STUN)) event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void protect(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getNewDamage()<=0) return;
        float damage=event.getNewDamage();
        if (event.getSource().getEntity() instanceof LivingEntity) combat(p);
        if (p.getOffhandItem().is(ArsenalItems.CURRENT_SHIELD.get())) {
            int cost=Math.min(5,charge(p));
            if (cost>0) { spend(p,cost); damage*=1-.1f*cost; }
        }
        var data=p.getPersistentData();
        for (String id : new String[]{"dynamo","overflow"}) {
            if (data.getLongOr("endless:shield_until_"+id,0L)<=p.level().getGameTime()) continue;
            float stored=data.getFloatOr("endless:shield_"+id,0f);
            float used=Math.min(stored,damage);
            if (used>0) { data.putFloat("endless:shield_"+id,stored-used); damage-=used; }
        }
        event.setNewDamage(damage);
    }
    @SubscribeEvent public static void dealt(LivingDamageEvent.Post event) {
        if (event.getSource().getEntity() instanceof ServerPlayer p && event.getEntity()!=p) combat(p);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || charge(p)==0) return;
        long now=p.level().getGameTime();
        if (now>=p.getPersistentData().getLongOr("endless:charge_decay",0L)) {
            spend(p,1); p.getPersistentData().putLong("endless:charge_decay",now+20);
        }
    }
}
