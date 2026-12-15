package dev.endless;

import dev.endless.housing.HomeTemplates;
import dev.endless.housing.Homes;
import dev.endless.housing.RoomModel;
import dev.endless.player.Emeralds;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.AdventureDialogs.Button;
import dev.endless.ui.HomePlan;
import dev.endless.ui.MenuNetwork;
import dev.endless.ui.UiText;
import net.minecraft.network.chat.Component;
import dev.endless.world.HousingSteward;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

final class HousingMenu {
    private final EndlessWorld world;
    private final AdventureDialogs dialogs;
    private final Map<UUID, Session> plans = new HashMap<>();
    private long sequence;

    private static final class Session {
        final long id;
        final Runnable back;
        final Map<Identifier, HomeTemplates.Template> catalog;
        final ArrayDeque<Homes.Room> capture = new ArrayDeque<>();
        final Set<HomePlan.Spot> captured = new HashSet<>();
        final Set<Identifier> waitingModels = new LinkedHashSet<>();
        Set<HomePlan.Spot> edges = Set.of();
        long balance;
        int x, z;

        Session(long id, Map<Identifier, HomeTemplates.Template> catalog, int x, int z, Runnable back) {
            this.id = id;
            this.back = back;
            this.catalog = catalog;
            this.x = x;
            this.z = z;
        }
    }

    HousingMenu(EndlessWorld world, AdventureDialogs dialogs) {
        this.world = world;
        this.dialogs = dialogs;
    }

    void register(IEventBus modBus, IEventBus gameBus) {
        HomePlan.register(modBus, this::action);
        gameBus.addListener(this::talk);
    }

    private void talk(PlayerInteractEvent.EntityInteract event) {
        if (!HousingSteward.isSteward(event.getTarget())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer p)) return;
        try { steward(p); }
        catch (IllegalStateException e) { dialogs.error(p,e); }
    }

    private void steward(ServerPlayer p) {
        requireSteward(p);
        var buttons = new ArrayList<Button>();
        Component title = Component.translatable("endless.station.housing");
        Component balance = Component.translatable("endless.home.balance", Emeralds.balance(p, world.store));
        if (Homes.owns(p)) {
            buttons.add(new Button(Component.translatable("endless.home.enter"), () -> { requireSteward(p); Homes.enter(p); }).icon(Items.OAK_DOOR));
            buttons.add(new Button(Component.translatable("endless.home.title"), () -> open(p, () -> steward(p))).icon(Items.CARTOGRAPHY_TABLE));
            dialogs.open(p,title,balance,buttons);
            return;
        }
        var starter = HomeTemplates.catalog(p.level().getServer()).get(HomeTemplates.STARTER);
        if (starter == null) throw new IllegalStateException("数据包中没有主屋");
        buttons.add(new Button(Component.translatable("endless.home.buy",starter.starterPrice()), () -> {
            requireSteward(p);
            if (HomeTemplates.catalog(p.level().getServer()).get(HomeTemplates.STARTER) != starter)
                throw new IllegalStateException("主屋报价已更新，请重新与管家交谈");
            Homes.buyHome(p, world.store);
            Homes.enter(p);
        }));
        var room = UiText.data(HomeTemplates.STARTER.toLanguageKey("endless.home.room"), starter.name());
        dialogs.openWithBody(p, title, List.of(
                new AdventureDialogs.Line(Items.EMERALD.getDefaultInstance(), balance),
                new AdventureDialogs.Line(Items.OAK_DOOR.getDefaultInstance(), room.append(" ×1"))), buttons);
    }

    private void requireSteward(ServerPlayer p) {
        world.idle(p);
        if (!p.isAlive() || p.isSpectator() || !HousingSteward.nearby(p))
            throw new IllegalStateException("请与主城的家园管家交谈");
    }

    void clear() { plans.clear(); }
    void forget(UUID id) { plans.remove(id); }

    private boolean mayPlan(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && Homes.owns(p) && world.store.active(p.getUUID()) == null;
    }

    void open(ServerPlayer p) { open(p, () -> MenuNetwork.open(p)); }

    void open(ServerPlayer p, Runnable back) {
        if (!mayPlan(p)) throw new IllegalStateException("当前无法管理家园");
        var at = Homes.standing(p);
        dialogs.handoff(p);
        start(p, at == null ? 0 : at.x(), at == null ? 0 : at.z(), "",back);
    }

    private void start(ServerPlayer p, int x, int z, String notice, Runnable back) {
        var plan = new Session(++sequence, HomeTemplates.catalog(p.level().getServer()), x, z, back);
        plans.put(p.getUUID(), plan);
        send(p, plan, notice);
    }

    private void send(ServerPlayer p, Session s, String notice) {
        var rooms = new ArrayList<HomePlan.Tile>();
        var visible = new HashSet<HomePlan.Spot>();
        var edges = new LinkedHashSet<HomePlan.Spot>();
        s.capture.clear();
        for (int z = s.z - HomePlan.RADIUS; z <= s.z + HomePlan.RADIUS; z++) {
            for (int x = s.x - HomePlan.RADIUS; x <= s.x + HomePlan.RADIUS; x++) {
                var room = Homes.roomAt(p, x, z);
                if (room == null) continue;
                rooms.add(new HomePlan.Tile(x, z, room.template(), room.rotation()));
                var spot = new HomePlan.Spot(x, z);
                visible.add(spot);
                if (!s.captured.contains(spot)) s.capture.add(room);
                for (var dir : Direction.Plane.HORIZONTAL) {
                    int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
                    if (Homes.available(p, nx, nz)) edges.add(new HomePlan.Spot(nx, nz));
                }
            }
        }
        s.captured.retainAll(visible);
        s.edges = edges;
        s.balance = Emeralds.balance(p, world.store);
        var products = new ArrayList<HomePlan.Product>();
        s.catalog.forEach((id, t) -> {
            long stock = Homes.stock(p, id);
            if (stock > 0 || dev.endless.player.Research.allowed(p, "decor", id))
                products.add(new HomePlan.Product(id, t.name(), t.price(), stock));
        });
        PacketDistributor.sendToPlayer(p, new HomePlan.View(s.id, s.x, s.z, s.balance, rooms, List.copyOf(edges), products, notice));
    }

    private void action(ServerPlayer p, HomePlan.Action a) {
        var s = plans.get(p.getUUID());
        if (s == null || s.id != a.id()) return;
        if (a.action() == HomePlan.CLOSE) { forget(p.getUUID()); return; }
        if (!mayPlan(p)) { dismiss(p, s); return; }
        if (a.action() == HomePlan.BACK) {
            forget(p.getUUID());
            try { s.back.run(); }
            catch (IllegalStateException unavailable) { PacketDistributor.sendToPlayer(p,new HomePlan.Done(s.id)); }
            return;
        }
        if (s.catalog != HomeTemplates.catalog(p.level().getServer())) {
            start(p, s.x, s.z, "区块配置已更新",s.back);
            return;
        }
        switch (a.action()) {
            case HomePlan.MODEL -> {
                if (s.catalog.containsKey(a.template())) s.waitingModels.add(a.template());
            }
            case HomePlan.PAN -> {
                if (Math.abs((long)a.x() - s.x) > 2 * HomePlan.RADIUS + 1 || Math.abs((long)a.z() - s.z) > 2 * HomePlan.RADIUS + 1) return;
                s.x = Math.clamp(a.x(), -3_750_000, 3_750_000);
                s.z = Math.clamp(a.z(), -3_750_000, 3_750_000);
                send(p, s, "");
            }
            case HomePlan.PLACE -> {
                if (!s.edges.contains(new HomePlan.Spot(a.x(), a.z())) || a.rotation() < 0 || a.rotation() > 3
                        || a.template().equals(HomeTemplates.STARTER) || !s.catalog.containsKey(a.template())) {
                    send(p, s, "此处无法拼接");
                    return;
                }
                try {
                    Homes.confirmRoom(p, world.store, a.template(), a.x(), a.z(), a.rotation());
                    s.x = a.x(); s.z = a.z();
                    send(p, s, "");
                } catch (IllegalStateException e) { send(p, s, e.getMessage()); }
            }
        }
    }

    void tick(MinecraftServer server) {
        var it = plans.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var p = server.getPlayerList().getPlayer(entry.getKey());
            var s = entry.getValue();
            if (p == null || !mayPlan(p)) {
                it.remove();
                if (p != null) PacketDistributor.sendToPlayer(p, new HomePlan.Done(s.id));
                continue;
            }
            if (s.catalog != HomeTemplates.catalog(server)) {
                var replacement = new Session(++sequence, HomeTemplates.catalog(server), s.x, s.z,s.back);
                entry.setValue(replacement);
                send(p, replacement, "区块配置已更新");
                continue;
            }
            if (server.getTickCount() % 10 == 0 && s.balance != Emeralds.balance(p, world.store)) send(p, s, "");
            var models = s.waitingModels.iterator();
            for (int i = 0; i < 2 && models.hasNext(); i++) {
                var id = models.next();
                models.remove();
                PacketDistributor.sendToPlayer(p, new HomePlan.Model(s.id, id, false, 0, 0, s.catalog.get(id).model()));
            }
            var room = s.capture.poll();
            if (room != null) snapshotRoom(p, s, room);
        }
    }

    private void snapshotRoom(ServerPlayer p, Session s, Homes.Room room) {
        var level = p.level().getServer().getLevel(Homes.DIMENSION);
        if (level == null) return;
        var pos = Homes.tileMin(p, room);
        var chunk = level.getChunkAt(pos);
        int minY = pos.getY();
        var sections = chunk.getSections();
        for (int i = 0; i < sections.length && level.getSectionYFromSectionIndex(i) * 16 < minY; i++) {
            if (!sections[i].hasOnlyAir()) {
                minY = level.getSectionYFromSectionIndex(i) * 16;
                break;
            }
        }
        int maxY = pos.getY() + 1;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            maxY = Math.max(maxY, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1);
        int height = Math.clamp(maxY - minY, 1, (level.getMaxY() + 1) - minY);
        // Blocks are already in world orientation. Capture only the owner's visible rooms, one chunk per server tick.
        var visual = RoomModel.capture(level, pos.atY(minY), height, pos.getY() + 11 - minY);
        s.captured.add(new HomePlan.Spot(room.x(), room.z()));
        PacketDistributor.sendToPlayer(p, new HomePlan.Model(s.id, room.template(), true, room.x(), room.z(), visual));
    }

    private void dismiss(ServerPlayer p, Session s) {
        forget(p.getUUID());
        PacketDistributor.sendToPlayer(p, new HomePlan.Done(s.id));
    }
}
