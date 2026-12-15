package dev.healthdisplay.client;

import dev.healthdisplay.DamageHit;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@EventBusSubscriber(modid = "health_display", value = Dist.CLIENT)
public final class DamageHitHandler {
    @SubscribeEvent public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(DamageHit.TYPE, (hit, context) -> {
            if (context.player().level().dimension() == hit.dimension()) {
                var head = hit.head();
                DamageNumbers.show(hit.target(), head.x, head.y, head.z, hit.amount(), hit.rgb());
            }
        });
    }

    private DamageHitHandler() {}
}
