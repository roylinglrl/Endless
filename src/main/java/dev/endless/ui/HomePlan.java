package dev.endless.ui;

import dev.endless.client.HomePlanModels;
import dev.endless.client.HomePlanScreen;
import dev.endless.housing.RoomModel;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class HomePlan {
    public static final int RADIUS = 2;
    public static final byte PAN = 1, PLACE = 2, MODEL = 3, CLOSE = 4, BACK = 5;

    public record Tile(int x, int z, Identifier template, int rotation) {}
    public record Spot(int x, int z) {}
    public record Product(Identifier id, String name, int price, long stock) {}

    public record View(long id, int centerX, int centerZ, long balance, List<Tile> rooms,
                       List<Spot> edges, List<Product> products, String notice) implements CustomPacketPayload {
        private static final Type<View> TYPE = HomePlan.type("home_plan");
        private static final StreamCodec<RegistryFriendlyByteBuf, List<Tile>> TILES = StreamCodec.<RegistryFriendlyByteBuf, Tile>of((b, t) -> {
            b.writeInt(t.x); b.writeInt(t.z); b.writeIdentifier(t.template); b.writeByte(t.rotation);
        }, b -> new Tile(b.readInt(), b.readInt(), b.readIdentifier(), b.readUnsignedByte())).apply(ByteBufCodecs.list());
        private static final StreamCodec<RegistryFriendlyByteBuf, List<Spot>> EDGES = StreamCodec.<RegistryFriendlyByteBuf, Spot>of((b, t) -> {
            b.writeInt(t.x); b.writeInt(t.z);
        }, b -> new Spot(b.readInt(), b.readInt())).apply(ByteBufCodecs.list());
        private static final StreamCodec<RegistryFriendlyByteBuf, List<Product>> PRODUCTS = StreamCodec.<RegistryFriendlyByteBuf, Product>of((b, t) -> {
            b.writeIdentifier(t.id); b.writeUtf(t.name); b.writeVarInt(t.price); b.writeVarLong(t.stock);
        }, b -> new Product(b.readIdentifier(), b.readUtf(), b.readVarInt(), b.readVarLong())).apply(ByteBufCodecs.list());
        private static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.of((b, v) -> {
            b.writeVarLong(v.id); b.writeInt(v.centerX); b.writeInt(v.centerZ); b.writeVarLong(v.balance);
            TILES.encode(b,v.rooms); EDGES.encode(b,v.edges); PRODUCTS.encode(b,v.products); b.writeUtf(v.notice);
        }, b -> new View(b.readVarLong(), b.readInt(), b.readInt(), b.readVarLong(), TILES.decode(b), EDGES.decode(b), PRODUCTS.decode(b), b.readUtf()));
        @Override public Type<View> type() { return TYPE; }
    }

    /** Each template or placed chunk is sent separately, without inventories or other block entity data. */
    public record Model(long id, Identifier template, boolean placed, int x, int z, RoomModel model)
            implements CustomPacketPayload {
        private static final Type<Model> TYPE = HomePlan.type("home_plan_model");
        private static final StreamCodec<RegistryFriendlyByteBuf, Model> CODEC = StreamCodec.of((b, m) -> {
            b.writeVarLong(m.id); b.writeIdentifier(m.template); b.writeBoolean(m.placed);
            b.writeInt(m.x); b.writeInt(m.z);
            RoomModel.STREAM_CODEC.encode(b, m.model);
        }, b -> new Model(b.readVarLong(), b.readIdentifier(), b.readBoolean(), b.readInt(), b.readInt(),
                RoomModel.STREAM_CODEC.decode(b)));
        @Override public Type<Model> type() { return TYPE; }
    }

    public record Action(long id, byte action, int x, int z, int rotation, Identifier template) implements CustomPacketPayload {
        private static final Type<Action> TYPE = HomePlan.type("home_plan_action");
        private static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of((b, a) -> {
            b.writeVarLong(a.id); b.writeByte(a.action); b.writeInt(a.x); b.writeInt(a.z);
            b.writeByte(a.rotation); b.writeIdentifier(a.template);
        }, b -> new Action(b.readVarLong(), b.readByte(), b.readInt(), b.readInt(), b.readByte(), b.readIdentifier()));
        @Override public Type<Action> type() { return TYPE; }
    }

    public record Done(long id) implements CustomPacketPayload {
        private static final Type<Done> TYPE = HomePlan.type("home_plan_done");
        private static final StreamCodec<RegistryFriendlyByteBuf, Done> CODEC = StreamCodec.of(
                (buf, done) -> buf.writeVarLong(done.id()), buf -> new Done(buf.readVarLong()));
        @Override public Type<Done> type() { return TYPE; }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("endless", path));
    }

    public static void register(IEventBus bus, BiConsumer<ServerPlayer, Action> handler) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("3")
                .playToClient(View.TYPE, View.CODEC, (v, ctx) -> {
                    if (HomePlanModels.begin(v)) HomePlanScreen.open(v);
                })
                .playToClient(Model.TYPE, Model.CODEC, (m, ctx) -> HomePlanModels.receive(m))
                .playToClient(Done.TYPE, Done.CODEC, (done, ctx) -> HomePlanScreen.dismiss(done.id()))
                .playToServer(Action.TYPE, Action.CODEC, (a, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer p) handler.accept(p, a);
                }));
    }

    private HomePlan() {}
}
