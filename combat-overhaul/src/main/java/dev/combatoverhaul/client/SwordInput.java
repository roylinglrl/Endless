package dev.combatoverhaul.client;

import dev.combatoverhaul.SwordChain;
import dev.combatoverhaul.SwordCombat;
import dev.combatoverhaul.SwingTiming;
import dev.combatoverhaul.mixin.BufferedAttack;
import dev.combatoverhaul.mixin.SelectedSlotSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@EventBusSubscriber(modid = "combat_overhaul", value = Dist.CLIENT)
public final class SwordInput {
    private static final SwordChain chain = new SwordChain();
    private static LocalPlayer owner;
    private static int serial, contactTick, target = -1;
    private static boolean prepared, buffered;

    public static boolean beginClick(Minecraft game) {
        prepared = false;
        target = -1;
        if (game.player != null && owner == game.player && chain.holding(owner) && owner.tickCount < chain.readyTick()) {
            if (chain.readyTick() - owner.tickCount <= 3) buffered = true;
            return false;
        }
        buffered = false;
        return true;
    }

    static int prepare(LocalPlayer player) {
        if (owner != player) chain.clear();
        owner = player;
        prepared = true;
        return chain.next(player);
    }

    static boolean holding(LocalPlayer player) { return owner == player && chain.holding(player); }

    public static boolean aim(Entity entity) {
        if (!prepared) return false;
        target = entity.getId();
        return true;
    }

    public static boolean commit() {
        if (!prepared) return false;
        prepared = false;
        int stage = chain.next(owner);
        var timing = SwingTiming.of(owner);
        chain.start(owner, stage, timing);
        contactTick = owner.tickCount + timing.contact();
        WeaponSwing.commitSword();
        ((SelectedSlotSync)Minecraft.getInstance().gameMode).combat_overhaul$syncSlot();
        ClientPacketDistributor.sendToServer(new SwordCombat.Stroke(++serial, owner.getInventory().getSelectedSlot(), target));
        return true;
    }

    @SubscribeEvent public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(SwordCombat.Impact.TYPE, (hit, context) -> {
            if (context.player() == owner && hit.serial() == serial && chain.holding(owner)) WeaponSwing.impact();
        });
        event.register(SwordCombat.Stage.TYPE, (reply, context) -> {
            if (context.player() != owner || reply.serial() != serial || !chain.holding(owner)) return;
            chain.correct(reply.stage());
            if (reply.stage() > 0) WeaponSwing.correctSword(reply.stage());
        });
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (owner == null) return;
        var game = Minecraft.getInstance();
        if (game.player != owner || !chain.holding(owner) || owner.isUsingItem()) {
            chain.clear();
            contactTick = 0;
            buffered = false;
            owner = null;
        } else if (contactTick != 0 && owner.tickCount >= contactTick) {
            owner.resetAttackStrengthTicker();
            contactTick = 0;
        }
        if (game.gui.screen() != null) buffered = false;
        if (buffered && owner != null && owner.tickCount >= chain.readyTick()) {
            buffered = false;
            ((BufferedAttack)game).combat_overhaul$startAttack();
        }
    }
}
