package dev.healthdisplay;

import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@Mod("health_display")
public final class HealthDisplay {
    public HealthDisplay(IEventBus modBus, ModContainer container) {
        HealthDisplayConfig.register(container);
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").optional()
                .playToClient(DamageHit.TYPE, DamageHit.CODEC));
        NeoForge.EVENT_BUS.addListener(HealthDisplay::damaged);
    }

    private static void damaged(LivingDamageEvent.Post event) {
        var target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level)) return;
        float amount = event.getHealthDamage() + event.getReduction(DamageContainer.Reduction.ABSORPTION);
        if (!(amount > 0) || !Float.isFinite(amount)) return;

        var head = new Vec3(target.getX(), target.getBoundingBox().maxY, target.getZ());
        var hit = new DamageHit(level.dimension(), target.getId(), head, amount, DamageKind.of(event.getSource()).rgb());
        level.getChunkSource().sendToTrackingPlayersFiltered(target, new ClientboundCustomPayloadPacket(hit),
                viewer -> NetworkRegistry.hasChannel(viewer.connection, DamageHit.TYPE.id()));
    }
}
