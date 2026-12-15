package dev.endless.ui;

import dev.endless.client.AdventureScreen;
import dev.endless.client.TalentTreeScreen;
import dev.endless.player.Talents;
import dev.endless.run.RunStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Actions and return destinations belong to the server-side page that issued them. */
public final class AdventureDialogs {
    public record Button(Component label, Consumer<CompoundTag> choose, int previewRow, ItemStack icon,
                         Component hint, boolean returnsToParent, boolean prominent, boolean enabled) {
        public Button(Component label, Consumer<CompoundTag> choose, int previewRow) {
            this(label, choose, previewRow, ItemStack.EMPTY, Component.empty(), false, false, true);
        }
        public Button(Component label, Consumer<CompoundTag> choose) { this(label, choose, -1); }
        public Button(Component label, int previewRow, Runnable action) { this(label, data -> action.run(), previewRow); }
        public Button(String label, Consumer<CompoundTag> choose) { this(UiText.literal(label), choose); }
        public Button(Component label, Runnable action) { this(label, data -> action.run()); }
        public Button(String label, Runnable action) { this(UiText.literal(label), action); }
        public Button icon(ItemLike item) { return icon(item.asItem().getDefaultInstance()); }
        public Button icon(ItemLike item, Component hint) { return icon(item.asItem().getDefaultInstance(), hint); }
        public Button icon(ItemStack stack) { return icon(stack, Component.empty()); }
        public Button icon(ItemStack stack, Component hint) {
            return new Button(label, choose, previewRow, stack.copy(), hint, returnsToParent, prominent, enabled);
        }
        public Button back() { return new Button(label, choose, previewRow, icon, hint, true, prominent, enabled); }
        public Button primary() { return new Button(label, choose, previewRow, icon, hint, returnsToParent, true, enabled); }
        public Button disabled() { return new Button(label, choose, previewRow, icon, hint, returnsToParent, prominent, false); }
    }

    public record Line(ItemStack icon, Component caption) {
        public Line(Component text) { this(ItemStack.EMPTY, text); }
        private static final StreamCodec<RegistryFriendlyByteBuf, Line> CODEC = StreamCodec.composite(
                ItemStack.OPTIONAL_STREAM_CODEC, Line::icon, ComponentSerialization.STREAM_CODEC, Line::caption, Line::new);
    }

    public record Action(Component label, int previewRow, ItemStack icon, Component hint, boolean returnsToParent, boolean prominent, boolean enabled) {
        private static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
                ComponentSerialization.STREAM_CODEC, Action::label, ByteBufCodecs.VAR_INT, Action::previewRow,
                ItemStack.OPTIONAL_STREAM_CODEC, Action::icon, ComponentSerialization.STREAM_CODEC, Action::hint,
                ByteBufCodecs.BOOL, Action::returnsToParent, ByteBufCodecs.BOOL, Action::prominent, ByteBufCodecs.BOOL, Action::enabled, Action::new);

        static Action of(Button button) {
            return new Action(button.label, button.previewRow, button.icon, button.hint, button.returnsToParent, button.prominent, button.enabled);
        }
    }

    /** The two indices remain stable even at the ends of a list. Only the server chooses the destination. */
    public record Pager(int index, int current, int total) {
        static final Pager NONE = new Pager(-1, 0, 1);
        static final StreamCodec<RegistryFriendlyByteBuf, Pager> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Pager::index, ByteBufCodecs.VAR_INT, Pager::current,
                ByteBufCodecs.VAR_INT, Pager::total, Pager::new);
    }

    private record PageTurn(Pager pager, int delta, IntConsumer open) implements Consumer<CompoundTag> {
        @Override public void accept(CompoundTag input) { open.accept(pager.current + delta); }
    }

    public static void paginate(List<Button> buttons, int current, int total, IntConsumer open) {
        if (total <= 1) return;
        var pager = new Pager(buttons.size(), current, total);
        var previous = new Button(UiText.tr("prev"), new PageTurn(pager, -1, open));
        var next = new Button(UiText.tr("next"), new PageTurn(pager, 1, open));
        buttons.add(current > 0 ? previous : previous.disabled());
        buttons.add(current + 1 < total ? next : next.disabled());
    }

    public record View(long id, long refreshOf, Pager pager, Component title, List<Line> lines, List<Action> buttons, Component inputLabel, boolean labeledIcons, boolean lobby) implements CustomPacketPayload {
        private static final Type<View> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless", "menu_page"));
        private static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, View::id, ByteBufCodecs.VAR_LONG, View::refreshOf, Pager.CODEC, View::pager,
                ComponentSerialization.STREAM_CODEC, View::title,
                Line.CODEC.apply(ByteBufCodecs.list()), View::lines, Action.CODEC.apply(ByteBufCodecs.list()), View::buttons,
                ComponentSerialization.STREAM_CODEC, View::inputLabel, ByteBufCodecs.BOOL, View::labeledIcons, ByteBufCodecs.BOOL, View::lobby, View::new);
        @Override public Type<View> type() { return TYPE; }
    }

    public record Choice(long id, int index, String input) implements CustomPacketPayload {
        private static final Type<Choice> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless", "menu_choice"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Choice> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Choice::id, ByteBufCodecs.VAR_INT, Choice::index,
                ByteBufCodecs.stringUtf8(20), Choice::input, Choice::new);
        @Override public Type<Choice> type() { return TYPE; }
    }

    private record TreeView(long id, List<Integer> learned, boolean opening) implements CustomPacketPayload {
        private static final Type<TreeView> TYPE = new Type<>(Identifier.parse("endless:talent_tree"));
        private static final StreamCodec<RegistryFriendlyByteBuf, TreeView> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, TreeView::id, ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(1024)), TreeView::learned,
                ByteBufCodecs.BOOL, TreeView::opening, TreeView::new);
        @Override public Type<TreeView> type() { return TYPE; }
    }

    public record TreeChange(long id, int node, boolean learn) implements CustomPacketPayload {
        private static final Type<TreeChange> TYPE = new Type<>(Identifier.parse("endless:talent_change"));
        private static final StreamCodec<RegistryFriendlyByteBuf, TreeChange> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, TreeChange::id, ByteBufCodecs.VAR_INT, TreeChange::node,
                ByteBufCodecs.BOOL, TreeChange::learn, TreeChange::new);
        @Override public Type<TreeChange> type() { return TYPE; }
    }

    private record Close(long id) implements CustomPacketPayload {
        private static final Type<Close> TYPE = new Type<>(Identifier.fromNamespaceAndPath("endless", "close_menu"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Close> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Close::id, Close::new);
        @Override public Type<Close> type() { return TYPE; }
    }

    private record Page(long id, List<Button> buttons, View view, boolean busy, Runnable reopenLobby, RunStore talentStore) {
        Page(long id, List<Button> buttons, View view) { this(id, buttons, view, false, null, null); }
    }
    private final Map<UUID, Page> pages = new HashMap<>();
    private long sequence;

    public void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("7")
                .playToClient(View.TYPE, View.CODEC, (view, context) -> AdventureScreen.open(view))
                .playToClient(TreeView.TYPE, TreeView.CODEC, (view, context) ->
                        TalentTreeScreen.receive(view.id(), view.learned(), view.opening()))
                .playToServer(TreeChange.TYPE, TreeChange.CODEC, (change, context) -> {
                    if (context.player() instanceof ServerPlayer player) changeTalent(player, change);
                })
                .playToClient(Close.TYPE, Close.CODEC, (close, context) -> AdventureScreen.dismiss(close.id()))
                .playToServer(Choice.TYPE, Choice.CODEC, (choice, context) -> {
                    if (context.player() instanceof ServerPlayer player) choose(player, choice);
                }));
    }

    public void open(ServerPlayer player, String title, String body, List<Button> buttons) {
        open(player, UiText.literal(title), UiText.literal(body), buttons);
    }

    public void open(ServerPlayer player, String title, String body, List<Button> buttons, String seedLabel) {
        open(player, UiText.literal(title), UiText.literal(body), buttons, UiText.literal(seedLabel));
    }

    public void open(ServerPlayer player, Component title, Component body, List<Button> buttons) {
        open(player, title, body, buttons, Component.empty());
    }

    public void open(ServerPlayer player, Component title, Component body, List<Button> buttons, Component seedLabel) {
        display(player, title, body.equals(Component.empty()) ? List.of() : List.of(new Line(body)), buttons, seedLabel, false);
    }

    public void openMain(ServerPlayer player, Component title, Line summary, List<Button> buttons) {
        display(player,title,List.of(summary),buttons,Component.empty(),true);
    }

    public void openSetup(ServerPlayer player, Component title, Component body, List<Button> buttons, Component inputLabel) {
        display(player, title, body.equals(Component.empty()) ? List.of() : List.of(new Line(body)), buttons, inputLabel, true);
    }

    public void openSetup(ServerPlayer player, Component title, List<Line> lines, List<Button> buttons) {
        display(player, title, lines, buttons, Component.empty(), true);
    }

    public void openLobby(ServerPlayer player, Component title, List<Line> lines, List<Button> buttons, Component inputLabel, Runnable reopen) {
        display(player,title,lines,buttons,inputLabel,true,reopen);
    }

    public void open(ServerPlayer player, String title, Item icon, String body, List<Button> buttons) {
        openWithBody(player, UiText.literal(title), List.of(new Line(icon.getDefaultInstance(), UiText.literal(body))), buttons);
    }

    public void openWithBody(ServerPlayer player, String title, List<Line> lines, List<Button> buttons) {
        openWithBody(player, UiText.literal(title), lines, buttons);
    }

    public void openWithBody(ServerPlayer player, Component title, List<Line> lines, List<Button> buttons) {
        display(player, title, lines, buttons, Component.empty(), false);
    }

    private void display(ServerPlayer player, Component title, List<Line> lines, List<Button> buttons, Component inputLabel, boolean labeledIcons) {
        display(player,title,lines,buttons,inputLabel,labeledIcons,null);
    }

    private void display(ServerPlayer player, Component title, List<Line> lines, List<Button> buttons, Component inputLabel, boolean labeledIcons, Runnable reopenLobby) {
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        var previous = pages.get(player.getUUID());
        long refreshOf = reopenLobby != null && previous != null && !previous.busy && previous.reopenLobby != null
                ? previous.id : 0;
        Pager pager = Pager.NONE;
        for (var button : buttons) {
            if (button.choose instanceof PageTurn turn) { pager = turn.pager; break; }
        }
        var view = new View(++sequence, refreshOf, pager, title, List.copyOf(lines),
                buttons.stream().map(Action::of).toList(), inputLabel, labeledIcons, reopenLobby != null);
        pages.put(player.getUUID(), new Page(view.id, List.copyOf(buttons), view, false, reopenLobby, null));
        PacketDistributor.sendToPlayer(player, view);
    }

    public void openTalents(ServerPlayer player, RunStore store, Runnable back) {
        Talents.requireCamp(player, store);
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        long id = ++sequence;
        var actions = List.of(new Button(Component.translatable("gui.back"), back).back());
        pages.put(player.getUUID(), new Page(id, actions, null, false, null, store));
        PacketDistributor.sendToPlayer(player, new TreeView(id, Talents.tree(player).learned(), true));
    }

    private void changeTalent(ServerPlayer player, TreeChange change) {
        Page page = pages.get(player.getUUID());
        if (page == null || page.id != change.id || page.busy || page.talentStore == null) return;
        if (player.containerMenu != player.inventoryMenu) { dismiss(player); return; }
        try {
            var tree = Talents.change(player, page.talentStore, change.node, change.learn);
            PacketDistributor.sendToPlayer(player, new TreeView(page.id, tree.learned(), false));
        } catch (IllegalStateException leftCamp) {
            dismiss(player);
        }
    }

    /** Give a custom screen a single-use return action without sending an ordinary dialog. */
    public long external(ServerPlayer player, Runnable back) {
        long id = ++sequence;
        List<Button> actions = back == null ? List.of() : List.of(new Button(Component.translatable("gui.back"), back).back());
        pages.put(player.getUUID(), new Page(id, actions, null));
        return id;
    }

    public void forget(UUID player) { pages.remove(player); }
    public long pageId(UUID player) {
        var page = pages.get(player);
        return page == null || page.view == null || page.busy ? -1 : page.id;
    }
    public void clear() { pages.clear(); }
    public void handoff(ServerPlayer player) { forget(player.getUUID()); }

    public void dismiss(ServerPlayer player) {
        var page = pages.remove(player.getUUID());
        if (page != null) PacketDistributor.sendToPlayer(player, new Close(page.id));
    }

    private void choose(ServerPlayer player, Choice choice) {
        var id = player.getUUID();
        var page = pages.get(id);
        if (page == null || page.busy || page.id != choice.id()) return;
        if (choice.index() == -1) { forget(id); return; }
        if (!player.isAlive() || player.containerMenu != player.inventoryMenu) { dismiss(player); return; }
        if (choice.index() < 0 || choice.index() >= page.buttons.size() || !page.buttons.get(choice.index()).enabled()) return;
        // Consume the old nonce before calling game code. A successor can be a dialog, custom screen or gameplay.
        var processing = new Page(page.id, page.buttons, page.view, true, page.reopenLobby, null);
        pages.put(id, processing);
        try {
            var input = new CompoundTag();
            if (page.view != null && !page.view.inputLabel.equals(Component.empty())) input.putString("seed", choice.input());
            page.buttons.get(choice.index()).choose.accept(input);
        } catch (IllegalStateException failure) {
            error(player, UiText.message(failure), page);
        } finally {
            if (pages.remove(id, processing)) PacketDistributor.sendToPlayer(player, new Close(page.id));
        }
    }

    public void error(ServerPlayer player, IllegalStateException failure) { error(player, UiText.message(failure), pages.get(player.getUUID())); }

    private void error(ServerPlayer player, Component reason, Page source) {
        List<Button> actions = List.of();
        if (source != null && source.reopenLobby != null) {
            actions = List.of(new Button(Component.translatable("gui.back"), source.reopenLobby).back());
        } else if (source != null && source.view != null) {
            actions = List.of(new Button(Component.translatable("gui.back"), () ->
                    display(player, source.view.title, source.view.lines, source.buttons, source.view.inputLabel, source.view.labeledIcons)).back());
        } else if (source != null && !source.buttons.isEmpty()) {
            actions = List.of(source.buttons.getFirst());
        }
        open(player, UiText.literal("当前无法操作"), reason, actions);
    }
}

