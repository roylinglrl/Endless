package dev.endless.player;

import io.netty.util.AttributeKey;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ConfigurationTask;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Per-connection capability, negotiated before the server restores the player's inventory. */
@EventBusSubscriber(modid = "endless")
final class AffixLink {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("endless", "affix_display_v1");
    private static final AttributeKey<Boolean> PRESENT = AttributeKey.valueOf(ID.toString());
    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(ID);

    private record Capability(boolean enabled) implements CustomPacketPayload {
        static final Type<Capability> TYPE = new Type<>(ID);
        @Override public Type<Capability> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().configurationBidirectional(Capability.TYPE,
                ByteBufCodecs.BOOL.map(Capability::new, Capability::enabled),
                (reply, context) -> {
                    context.connection().channel().attr(PRESENT).set(reply.enabled());
                    context.finishCurrentTask(TASK);
                },
                (request, context) -> {
                    boolean enabled = ModList.get().isLoaded("ui_display");
                    context.connection().channel().attr(PRESENT).set(enabled);
                    context.reply(new Capability(enabled));
                });
    }

    @SubscribeEvent public static void configure(RegisterConfigurationTasksEvent event) {
        var listener = event.getListener();
        if (listener.getConnection().isMemoryConnection() || !listener.hasChannel(Capability.TYPE)) return;
        event.register(new ICustomConfigurationTask() {
            @Override public void run(Consumer<CustomPacketPayload> send) { send.accept(new Capability(false)); }
            @Override public ConfigurationTask.Type type() { return TASK; }
        });
    }

    static boolean enabled(ServerPlayer player) {
        return player.connection != null && enabled(player.connection.getConnection());
    }

    static boolean enabled(Connection connection) {
        if (connection.isMemoryConnection()) return ModList.get().isLoaded("ui_display");
        return Boolean.TRUE.equals(connection.channel().attr(PRESENT).get());
    }

    private AffixLink() {}
}
