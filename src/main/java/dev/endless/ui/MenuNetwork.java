package dev.endless.ui;

import java.util.function.Consumer;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class MenuNetwork {
    private static Consumer<ServerPlayer> home;

    private MenuNetwork() {}

    public record OpenMenu() implements CustomPacketPayload {
        public static final OpenMenu INSTANCE = new OpenMenu();
        static final Type<OpenMenu> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless", "open_menu"));
        @Override public Type<OpenMenu> type() { return TYPE; }
    }

    public record ReturnToCity() implements CustomPacketPayload {
        public static final ReturnToCity INSTANCE = new ReturnToCity();
        static final Type<ReturnToCity> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless", "return_to_city"));
        @Override public Type<ReturnToCity> type() { return TYPE; }
    }

    public static void init(IEventBus modBus, Consumer<ServerPlayer> openMainMenu, Consumer<ServerPlayer> returnToCity) {
        home = openMainMenu;
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1")
                .playToServer(OpenMenu.TYPE, StreamCodec.unit(OpenMenu.INSTANCE), (packet, context) -> {
                    if (context.player() instanceof ServerPlayer player && player.isAlive()
                            && player.containerMenu == player.inventoryMenu) open(player);
                })
                .playToServer(ReturnToCity.TYPE, StreamCodec.unit(ReturnToCity.INSTANCE), (packet, context) -> {
                    if (context.player() instanceof ServerPlayer player && player.isAlive()
                            && player.containerMenu == player.inventoryMenu) returnToCity.accept(player);
                }));
    }

    public static void open(ServerPlayer player) {
        home.accept(player);
    }
}
