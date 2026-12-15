package dev.endless;

import dev.endless.player.DungeonCoins;
import dev.endless.player.ExpeditionKit;
import dev.endless.world.RoomLab;
import dev.endless.world.BuildingStudio;
import dev.endless.world.RoundCricket;
import dev.endless.player.ExpeditionReport;
import dev.endless.player.ArsenalItems;
import dev.endless.player.ReturningBladeProjectile;
import dev.endless.player.ItemUses;
import dev.endless.player.Emeralds;
import dev.endless.housing.Homes;
import dev.endless.player.RunRelics;
import dev.endless.player.StarterKits;
import dev.endless.player.Talents;
import dev.endless.run.RunStore;
import dev.endless.run.RunStore.Run;
import dev.endless.run.RouteRules;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.Codex;
import dev.endless.ui.MenuNetwork;
import dev.endless.world.Arena;
import dev.endless.world.Hub;
import dev.endless.world.HousingSteward;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.common.Mod;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("endless")
public final class EndlessWorld {
    RunStore store;
    PartyLobby lobby;
    private final AdventureDialogs dialogs = new AdventureDialogs();
    final AdventureMenu menus = new AdventureMenu(this, dialogs);
    final HousingMenu housing = new HousingMenu(this, dialogs);
    private final RewardMenu rewards = new RewardMenu(this);

    public EndlessWorld(IEventBus modBus) {
        ArsenalItems.register(modBus);
        ReturningBladeProjectile.register(modBus);
        RoundCricket.register(modBus);
        dev.endless.world.BoatDog.register(modBus);
        ItemUses.register(modBus);
        Arena.register(modBus);
        RunRelics.init(p -> store == null ? null : store.active(p.getUUID()));
        MenuNetwork.init(modBus, menus::main, this::returnFromPause);
        Codex.init(modBus, dialogs);
        var bus = NeoForge.EVENT_BUS;
        housing.register(modBus, bus);
        bus.addListener(this::started);
        bus.addListener(this::stopped);
        bus.addListener(this::interact);
        dialogs.register(modBus);
        bus.addListener(this::respawn);
        bus.addListener(this::respawnPosition);
        bus.addListener(this::login);
        bus.addListener(this::logout);
        bus.addListener(this::death);
        bus.addListener(this::tick);
    }

    private void started(ServerStartedEvent event) {
        try {
            store = new RunStore(event.getServer().getWorldPath(LevelResource.ROOT).resolve("data/endless/runs.json"));
        } catch (IOException e) {
            throw new UncheckedIOException("读取无尽世界战局失败", e);
        }
        lobby = new PartyLobby();
        if (Arena.isAvailable(event.getServer())) {
            Arena.reconcile(event.getServer(), store.runs().stream().map(Run::slot).collect(java.util.stream.Collectors.toSet()));
        }
    }

    private void stopped(ServerStoppedEvent event) {
        dialogs.clear();
        menus.clear();
        housing.clear();
        store = null;
        lobby = null;
    }

    void toCity(ServerPlayer p) {
        idle(p);
        if (BuildingStudio.inside(p)) BuildingStudio.leave(p);
        if (RoomLab.inside(p)) RoomLab.leave(p);
        if (p.level().getServer().getLevel(Hub.DIMENSION) == null) throw new IllegalStateException("主城维度不可用");
        if (!Hub.inCamp(p) && !Homes.inHome(p)) CampTravel.remember(p);
        camp(p);
    }

    private void returnFromPause(ServerPlayer p) {
        if (Hub.inCamp(p) || p.level().dimension().equals(Arena.DIMENSION)) return;
        try {
            toCity(p);
        } catch (IllegalStateException e) {
            dialogs.error(p, e);
        }
    }

    void home(ServerPlayer p) {
        idle(p);
        if (!Hub.inCamp(p)) throw new IllegalStateException("请先到达主城");
        CampTravel.home(p);
        lobby.leave(p.getUUID());
    }

    private void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || store == null) return;
        var pos = event.getPos();
        if (!p.isWithinBlockInteractionRange(pos, 0)) return;
        var run = store.active(p.getUUID());
        String station;
        if (run == null) {
            station = Hub.station(p, pos);
        } else {
            int depth = visitedRoom(p, run);
            station = depth < 0 ? "" : Arena.station(p, run.slot(), depth, pos);
            if (depth >= 0 && station.isEmpty() && event.getHand() == InteractionHand.MAIN_HAND
                    && Arena.visitForest(p, run, pos)) {
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }
        }
        if (station.isEmpty()) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        try {
            switch (station) {
                case "start" -> menus.depart(p);
                case "party" -> menus.party(p);
                case "codex" -> Codex.open(p);
                case "talents" -> menus.talents(p);
                case "home" -> home(p);
                case "claim" -> claim(p, pos);
                case "travel" -> menus.travel(p);
            }
        } catch (IllegalStateException e) {
            dialogs.error(p, e);
        }
    }

    void idle(ServerPlayer player) {
        if (store.active(player.getUUID()) != null) throw new IllegalStateException("冒险进行中");
    }

    void requireCity(ServerPlayer player) {
        idle(player);
        if (!Hub.inCamp(player)) throw new IllegalStateException("请先到达无尽主城");
    }

    Run requireRun(ServerPlayer player) {
        var run = store.active(player.getUUID());
        if (run == null) throw new IllegalStateException("当前没有战局");
        return run;
    }

    void start(ServerPlayer leader, long seed) {
        start(leader, seed, null);
    }

    void start(ServerPlayer leader, long seed, String theme) {
        var server = leader.level().getServer();
        if (theme != null) {
            if (!ModAdmin.enabled(leader)) throw new dev.endless.ui.UiText.Failure("admin_disabled");
            if (!dev.endless.run.Campaign.Opening.THEMES.contains(theme)) throw new dev.endless.ui.UiText.Failure("unknown_stage_theme");
        }
        var roster = lobby.startRoster(leader.getUUID());
        if (!Arena.isAvailable(server)) throw new IllegalStateException("地牢维度不可用");
        if (server.getWorldData().getDifficulty() == Difficulty.PEACEFUL) throw new IllegalStateException("战斗需要简单或更高的世界难度");
        var loadouts = new HashMap<UUID, StarterKits.Kit>();
        for (var id : roster) {
            var p = server.getPlayerList().getPlayer(id);
            if (p == null || !p.isAlive() || !Hub.inCamp(p)) throw new IllegalStateException("所有队员都需要到达主城");
            idle(p);
            var kit = StarterKits.selected(p);
            if (kit == null) throw new dev.endless.ui.UiText.Failure("member_kit",p.getGameProfile().name());
            loadouts.put(id, kit);
        }
        var settings = CampaignMenu.settings(leader);
        var rules = RouteRules.current(server);
        var run = theme == null ? store.start(roster, seed, settings, rules, CampaignMenu.opening(leader)) : store.startSingleStage(roster, seed, settings, rules, theme);
        try {
            prepare(server, run);
            for (var p : online(server, run)) {
                ExpeditionKit.start(p, loadouts.get(p.getUUID()), seed ^ (0x94d049bb133111ebL * (run.teamIndex(p.getUUID())+1L)));
                RunRelics.clear(p);
                dialogs.dismiss(p);
                enter(p, run);
                heal(p);
            }
        } catch (RuntimeException error) {
            store.finish(leader.getUUID(), false);
            for (var p : online(server, run)) returnToCamp(p);
            Arena.cleanup(server, run.slot(), run.depth());
            throw error;
        }
        roster.forEach(lobby::leave);
    }

    private static void prepare(MinecraftServer server, Run run) {
        Arena.prepare(server, run);
        updateSigns(server, run, run.depth());
    }

    private static void updateSigns(MinecraftServer server, Run run, int depth) {
        Arena.updateSigns(server, run, depth);
    }

    private static List<ServerPlayer> online(MinecraftServer server, Run run) {
        return run.members().stream().map(server.getPlayerList()::getPlayer).filter(java.util.Objects::nonNull).toList();
    }

    private void enter(ServerPlayer player, Run run) {
        RewardMenu.closePersonal(player);
        Arena.enter(player, run.slot(), run.depth());
        Talents.apply(player, store);
        campaignAttributes(player,run);
        player.setGameMode(run.down().contains(player.getUUID()) ? GameType.SPECTATOR : GameType.ADVENTURE);
        player.resetFallDistance();
    }

    private static void heal(ServerPlayer player) {
        player.clearFire();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
    }

    private static final Identifier GROWTH = Identifier.fromNamespaceAndPath("endless", "expedition_growth");
    private static void campaignAttributes(ServerPlayer p, Run run) {
        var damage = p.getAttribute(Attributes.ATTACK_DAMAGE);
        var health = p.getAttribute(Attributes.MAX_HEALTH);
        damage.removeModifier(GROWTH);
        health.removeModifier(GROWTH);
        if (run != null && run.campaignRun()) {
            int ranks = run.tierAt(run.depth()) - 1;
            damage.addTransientModifier(new AttributeModifier(GROWTH, ranks * .65, AttributeModifier.Operation.ADD_VALUE));
            health.addTransientModifier(new AttributeModifier(GROWTH, ranks * 1.5 - (run.rule("last_stand") ? 6 : 0), AttributeModifier.Operation.ADD_VALUE));
        }
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    private static void camp(ServerPlayer player) {
        Arena.camp(player);
        player.setGameMode(GameType.ADVENTURE);
        player.resetFallDistance();
    }

    private void returnToCamp(ServerPlayer p) {
        RewardMenu.closePersonal(p);
        ExpeditionReport.settle(p,store);
        campaignAttributes(p,null);
        RunRelics.clear(p);
        Talents.clear(p);
        ExpeditionKit.restore(p);
        camp(p);
        heal(p);
        Emeralds.collect(p, store);
    }

    private int visitedRoom(ServerPlayer p, Run run) {
        int depth = Arena.roomDepth(p,run.slot());
        return run.visited(depth) ? depth : -1;
    }

    void visit(ServerPlayer p, int depth) {
        var run = requireRun(p);
        if (!run.cleared() || !run.visited(depth) || run.down().contains(p.getUUID())) {
            throw new IllegalStateException("该地图当前无法回访");
        }
        RewardMenu.closePersonal(p);
        updateSigns(p.level().getServer(), run, depth);
        Arena.enter(p, run.slot(), depth);
    }

    int claimDepth(ServerPlayer p, Run run) {
        int depth = visitedRoom(p, run);
        if (depth < 0 || (depth == run.depth() && !run.cleared()) || run.down().contains(p.getUUID()) || p.isSpectator()) {
            throw new IllegalStateException("需在已通关的地图内领取");
        }
        return depth;
    }

    private void claim(ServerPlayer p, BlockPos pos) {
        var run = requireRun(p);
        int depth = visitedRoom(p, run);
        if (depth < 0 || p.isSpectator() || run.down().contains(p.getUUID())) return;
        if (depth == run.depth() && !run.cleared()) {
            p.sendOverlayMessage(Component.translatable("endless.room.chest_locked"));
            return;
        }
        rewards.open(p, run, depth, pos);
    }

    void leave(ServerPlayer p) {
        var run = requireRun(p);
        if (p.containerMenu != p.inventoryMenu) p.closeContainer();
        store.leave(p.getUUID());
        returnToCamp(p);
        menus.settlement(p);
        if (run.members().size() == 1) Arena.cleanup(p.level().getServer(), run.slot(), run.depth());
    }

    private void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var run = store.active(p.getUUID());
        ExpeditionKit.migrateLegacy(p, store.earnedEmeralds(p.getUUID()) > 0);
        if (run == null) {
            if (ExpeditionKit.hasKit(p) || p.level().dimension().equals(Arena.DIMENSION)) returnToCamp(p);
            else Hub.onLogin(p);
            Emeralds.collect(p, store);
            return;
        }
        if (!ExpeditionKit.resume(p)) {
            // A run can reach disk before a player's inventory snapshot during an interrupted launch.
            leave(p);
            return;
        }
        DungeonCoins.migrate(p, store);
        prepare(p.level().getServer(), run);
        boolean revivedOffline = p.isSpectator() && !run.down().contains(p.getUUID());
        enter(p, run);
        if (revivedOffline) heal(p);
    }

    private void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        dialogs.forget(event.getEntity().getUUID());
        housing.forget(event.getEntity().getUUID());
        if (lobby != null) lobby.leave(event.getEntity().getUUID());
    }

    private void respawn(PlayerEvent.PlayerRespawnEvent event) {
        dialogs.forget(event.getEntity().getUUID());
        if (!event.isEndConquered() && event.getEntity() instanceof ServerPlayer p && store.active(p.getUUID()) == null) {
            Hub.onRespawn(p);
        }
    }

    private void respawnPosition(PlayerRespawnPositionEvent event) {
        if (!event.isFromEndFight() && store.active(event.getEntity().getUUID()) == null) Hub.respawnPosition(event);
    }

    private void death(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || store == null) return;
        var run = store.active(p.getUUID());
        if (run == null) return;
        store.down(p.getUUID());
        event.setCanceled(true);
        p.setHealth(1);
        p.clearFire();
        p.setGameMode(GameType.SPECTATOR);
    }

    private void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (store == null) return;
        housing.tick(server);
        if (server.getTickCount() % 10 != 0) return;
        menus.refreshLobbies(server);
        if (server.getTickCount() % 20 == 0) HousingSteward.maintain(server.getLevel(Hub.DIMENSION));
        var housingLevel = server.getLevel(Homes.DIMENSION);
        if (housingLevel != null) for (var p : List.copyOf(housingLevel.players())) Homes.guard(p);
        for (Run run : store.runs()) {
            var players = online(server, run);
            if (players.isEmpty()) continue;
            var key = players.getFirst().getUUID();
            var down = run.down();
            if (run.rule("darkness") && server.getTickCount()%80 == 0) for (var p : players) {
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS,100,0,false,false,false));
            }
            if (players.stream().allMatch(p -> down.contains(p.getUUID()))) {
                if (store.revive(key)) {
                    var revived = store.active(key);
                    updateSigns(server,revived,revived.depth());
                    for (var p : players) {
                        enter(p, revived);
                        heal(p);
                    }
                } else {
                    defeat(server, run, players);
                }
                continue;
            }
            for (var p : players) {
                if (visitedRoom(p, run) < 0) enter(p, run);
            }
            if (!run.cleared()) {
                if (players.stream().noneMatch(p -> !p.isSpectator() && Arena.inRoom(p,run.slot(),run.depth()))) continue;
                if (server.getWorldData().getDifficulty() == Difficulty.PEACEFUL) continue;
                if (!Arena.rewardAllowed(server,run.slot(),run.depth())) continue;
                store.clear(key);
                var cleared = store.active(key);
                updateSigns(server, cleared, cleared.depth());
                for (var p : players) {
                    if (down.contains(p.getUUID())) enter(p, cleared);
                    if (down.contains(p.getUUID())) heal(p);
                }
                continue;
            }
            var options = run.options();
            if (options.isEmpty()) continue;
            var voters = players.stream().filter(p -> !down.contains(p.getUUID())).toList();
            int choice = 0;
            int[] tally = new int[options.size()];
            int needed = run.unanimous() ? voters.size() : voters.size() / 2 + 1;
            for (var voter : voters) {
                int pad = Arena.routePad(voter,run.slot(),run.depth());
                if (pad >= 1 && pad <= options.size()) {
                    if (++tally[pad-1] >= needed) choice = pad;
                }
            }
            if (choice == 0) continue;
            store.advance(key, choice - 1);
            var next = store.active(key);
            updateSigns(server, next, run.depth());
            prepare(server, next);
            players.forEach(p -> enter(p, next));
        }
    }

    private void defeat(MinecraftServer server, Run run, List<ServerPlayer> players) {
        store.finish(players.getFirst().getUUID(),false);
        for (var p : players) {
            returnToCamp(p);
            menus.settlement(p);
        }
        Arena.cleanup(server,run.slot(),run.depth());
    }
}
