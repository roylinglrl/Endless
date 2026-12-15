package dev.endless;

import dev.endless.player.DungeonCoins;
import dev.endless.housing.Homes;
import dev.endless.player.ArsenalItems;
import dev.endless.player.Emeralds;
import dev.endless.player.RunRelics;
import dev.endless.player.StarterKits;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.AdventureDialogs.Button;
import dev.endless.ui.AdventureDialogs.Line;
import dev.endless.run.Campaign;
import dev.endless.ui.Codex;
import dev.endless.ui.UiText;
import dev.endless.world.Hub;
import dev.endless.world.RoomLab;
import dev.endless.world.BuildingStudio;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;

import static dev.endless.ui.UiText.tr;

final class AdventureMenu {
    private final EndlessWorld world;
    private final AdventureDialogs dialogs;
    private final LoadoutMenu loadouts;
    private final Map<UUID, LobbyPage> openLobbies = new HashMap<>();
    static final Runnable CLOSE = () -> {};

    AdventureMenu(EndlessWorld world, AdventureDialogs dialogs) {
        this.world = world;
        this.dialogs = dialogs;
        this.loadouts = new LoadoutMenu(world, dialogs);
    }

    static Button back(Runnable target) { return new Button(tr("back"), target).back(); }

    void main(ServerPlayer p) {
        if (BuildingStudio.inside(p)) {
            if (!ModAdmin.enabled(p)) BuildingStudio.leave(p);
            else BuildingStudio.menu(p, dialogs);
            return;
        }
        if (RoomLab.inside(p)) {
            if (!ModAdmin.enabled(p)) RoomLab.leave(p);
            else if (RoomLab.inDamageRange(p)) ModAdmin.damageRangeMenu(p, dialogs);
            else ModAdmin.previewMenu(p,dialogs);
            return;
        }
        var run = world.store.active(p.getUUID());
        var buttons = new ArrayList<Button>();
        Runnable home = () -> main(p);
        Component stats;
        if (run == null) {
            Emeralds.collect(p, world.store);
            long pending = Emeralds.uncollected(p, world.store);
            var balance = tr("emerald_balance", Emeralds.balance(p, world.store));
            if (pending > 0) balance.append("    ").append(tr("pending", pending));
            stats = balance;
            if (Hub.inCamp(p)) {
                buttons.add(new Button(tr("hall"), () -> hall(p, new Entry(false, home))).icon(ArsenalItems.TRAIL_SWORD.get()).primary());
                buttons.add(partyLink(p, new Entry(true, home)));
                buttons.add(new Button(tr("talent_tree"), () -> dialogs.openTalents(p, world.store, home)).icon(Items.NETHER_STAR));
                buttons.add(new Button(tr("research"), () -> ProgressMenu.open(p, world.store, dialogs)).icon(Items.ENCHANTED_BOOK));
                buttons.add(new Button(tr("jobs"), () -> ProgressMenu.quests(p, world.store, dialogs)).icon(Items.WRITABLE_BOOK));
            } else {
                buttons.add(new Button(tr("return_city"), () -> world.toCity(p)).icon(Items.LODESTONE));
                buttons.add(partyLink(p, new Entry(true, home)));
            }
            if (Homes.owns(p)) buttons.add(new Button(tr("housing"), () -> world.housing.open(p,home)).icon(Items.OAK_DOOR));
            if (world.store.lastReceipt(p.getUUID()) != null)
                buttons.add(new Button(tr("last_report"), () -> ProgressMenu.last(p,dialogs,home)).icon(Items.PAPER));
            if (Hub.inCamp(p) && CampTravel.hasOrigin(p))
                buttons.add(new Button(tr("return_origin"), () -> world.home(p)).icon(Items.RECOVERY_COMPASS));
        } else {
            var progress = Component.literal(Integer.toString(run.stage()));
            if (!run.mode().equals("endless")) progress.append(" / "+run.stages());
            var summary = tr("run_summary",progress,UiText.stageTheme(run.themeAt(run.depth())),
                    run.tierAt(run.depth()),CampaignMenu.difficulty(run.difficulty()),CampaignMenu.label(run.mode()),
                    run.lives(),DungeonCoins.count(p),Long.toString(run.seed()));
            if (!run.modifiers().isEmpty()) summary.append("\n").append(CampaignMenu.ruleNames(run.modifiers()));
            stats = summary;
            buttons.add(new Button(tr("route"), () -> travel(p,home)).icon(Items.MAP));
            var relics = RunRelics.owned(p);
            var relicIcon = relics.isEmpty() ? RunRelics.catalog(p).stream().findFirst() : java.util.Optional.of(relics.getFirst());
            buttons.add(new Button(tr("held_relics"), () -> RunRelics.show(p,dialogs,home))
                    .icon(relicIcon.map(RunRelics.Relic::iconStack).orElseGet(Items.BOOK::getDefaultInstance)));
            buttons.add(new Button(tr("extract"), () -> confirmLeave(p,home)).icon(Items.OAK_DOOR));
        }
        buttons.add(new Button(tr("codex"), () -> Codex.open(p,home)).icon(Items.BOOK));
        if (ModAdmin.authorized(p)) buttons.add(new Button(Component.translatable("endless.admin.title"),
                () -> ModAdmin.open(p,dialogs,world,home)).icon(Items.COMMAND_BLOCK));
        dialogs.openMain(p,tr("main"),new Line((run == null ? Items.EMERALD : Items.MAP).getDefaultInstance(),stats),buttons);
    }

    private Button partyLink(ServerPlayer p, Entry entry) {
        boolean invited = world.lobby.inviter(p.getUUID()) != null;
        return new Button(tr(invited ? "party_invited" : "party"), () -> party(p,entry))
                .icon(invited ? Items.GOAT_HORN : Items.PLAYER_HEAD);
    }

    // The two halls link to one another. Going back unwinds to the entry point even after switching repeatedly.
    private record Entry(boolean partyFirst, Runnable exit) {}

    void talents(ServerPlayer p) {
        world.requireCity(p);
        dialogs.openTalents(p, world.store, CLOSE);
    }

    void depart(ServerPlayer p) { hall(p,new Entry(false,CLOSE)); }
    void party(ServerPlayer p) { party(p,new Entry(true,CLOSE)); }

    private record Member(UUID id, StarterKits.Kit kit, boolean ready, boolean atHub) {}

    private record LobbyState(boolean grouped, List<Member> members, Campaign campaign, Campaign.Opening opening, UUID inviter,
                              int requests, boolean published, boolean peaceful) {
        long waiting() {
            return members.stream().skip(1).filter(m -> !m.ready || m.kit == null || !m.atHub).count();
        }
    }

    private record LobbyPage(long id, BooleanSupplier changed, Runnable refresh) {}

    private LobbyState state(ServerPlayer p) {
        var lobby = world.lobby;
        var id = p.getUUID();
        var leaderId = lobby.leaderOf(id);
        var players = p.level().getServer().getPlayerList();
        var leader = players.getPlayer(leaderId);
        var roster = lobby.joined(id) ? lobby.members(leaderId) : List.of(id);
        var members = roster.stream().map(memberId -> {
            var member = players.getPlayer(memberId);
            return new Member(memberId, member == null ? null : StarterKits.selected(member), lobby.isReady(memberId),
                    member != null && member.isAlive() && Hub.inCamp(member));
        }).toList();
        return new LobbyState(lobby.joined(id),members,CampaignMenu.settings(leader == null ? p : leader),
                CampaignMenu.opening(leader == null ? p : leader),lobby.inviter(id),
                lobby.isLeader(id) ? lobby.applicants(id).size() : 0, lobby.joined(id) && lobby.published(leaderId),
                p.level().getServer().getWorldData().getDifficulty() == Difficulty.PEACEFUL);
    }

    private void showLobby(ServerPlayer p, Component title, Component summary, LobbyState state, List<Button> buttons, boolean seed, Runnable refresh) {
        var lines = new ArrayList<Line>();
        for (var member : state.members) {
            var playerName = name(p,member.id);
            Component role = playerName;
            if (state.grouped) {
                if (member.id.equals(state.members.getFirst().id)) role = tr("leader_name",playerName)
                        .withColor(member.atHub ? 0xE2C180 : 0xA5AAA9);
                else if (member.ready && member.atHub && member.kit != null) role = tr("ready_name",playerName).withColor(0xA2C9AA);
                else role = tr("unready_name",playerName).withColor(member.atHub ? 0xDDC18A : 0xA5AAA9);
            }
            var status = member.kit == null ? tr("lobby.no_kit") : member.kit.displayName();
            if (!member.atHub) status = tr("lobby.away");
            var memberIcon = member.kit == null ? Items.PLAYER_HEAD.getDefaultInstance() : LoadoutMenu.icon(member.kit);
            lines.add(new Line(memberIcon, role.copy().append("\n").append(status.withStyle(ChatFormatting.GRAY))));
        }
        lines.add(new Line(Items.MAP.getDefaultInstance(),summary));
        dialogs.openLobby(p,title,lines,buttons,seed ? tr("seed_input") : Component.empty(),refresh);
        watch(p,() -> !state.equals(state(p)),refresh);
    }

    private void watch(ServerPlayer p, BooleanSupplier changed, Runnable refresh) {
        openLobbies.put(p.getUUID(),new LobbyPage(dialogs.pageId(p.getUUID()),changed,refresh));
    }

    void refreshLobbies(MinecraftServer server) {
        if (openLobbies.isEmpty()) return;
        for (var id : List.copyOf(openLobbies.keySet())) {
            var page = openLobbies.get(id);
            var p = server.getPlayerList().getPlayer(id);
            if (p == null || dialogs.pageId(id) != page.id || world.store.active(id) != null) {
                openLobbies.remove(id);
            } else if (page.changed.getAsBoolean()) {
                page.refresh.run();
            }
        }
    }

    void clear() { openLobbies.clear(); }

    private void hall(ServerPlayer p, Entry entry) {
        hall(p,entry,null);
    }

    void singleStageHall(ServerPlayer p, String theme, Runnable chooseTheme) {
        hall(p,new Entry(false,chooseTheme),theme);
    }

    private void hall(ServerPlayer p, Entry entry, String theme) {
        world.idle(p);
        boolean test = theme != null;
        if (test && (!ModAdmin.enabled(p) || !Hub.inCamp(p) || !world.lobby.leaderOf(p.getUUID()).equals(p.getUUID()))) {
            main(p);
            return;
        }
        if (!Hub.inCamp(p)) { party(p,entry); return; }
        var id = p.getUUID();
        var state = state(p);
        boolean leader = world.lobby.leaderOf(id).equals(id);
        Runnable reopen = () -> hall(p,entry,theme);
        Runnable back = entry.partyFirst() ? () -> party(p,entry) : entry.exit();
        var buttons = new ArrayList<Button>();
        var kit = StarterKits.selected(p);
        buttons.add(departureAction(p,state,reopen,theme).primary());
        if (kit != null) buttons.add(changeKit(p,kit,reopen));
        int rank = state.campaign.difficulty();
        var detail = DifficultyPreview.tooltip(rank,state.members.size(),state.campaign.rules().contains("life_contract"));
        var difficulty = new Button(tr("difficulty_value",CampaignMenu.difficulty(rank)), () ->
                CampaignMenu.chooseDifficulty(world,dialogs,p,reopen,reopen)).icon(CampaignMenu.difficultyIcon(rank),detail);
        buttons.add(leader ? difficulty : difficulty.disabled());
        if (leader) {
            if (test) buttons.add(new Button(tr("rules_count",state.campaign.rules().size()),
                    () -> CampaignMenu.rules(world,dialogs,p,reopen)).icon(Items.WRITABLE_BOOK));
            else buttons.add(new Button(tr("settings"), () -> CampaignMenu.open(world,dialogs,p,reopen)).icon(Items.COMPARATOR));
            if (state.members.size() < 4) buttons.add(inviteButton(p,reopen));
        }
        if (!test) buttons.add(partyLink(p,entry));
        if (back != CLOSE) buttons.add(back(back));
        Component title = test ? Component.translatable("endless.admin.stage_setup",UiText.stageTheme(theme)) : tr("hall");
        var summary = test ? tr(Campaign.Opening.forTheme(theme).label)
                : CampaignMenu.describe(state.campaign);
        if (test && !state.campaign.rules().isEmpty()) summary = summary.copy().append("\n").append(CampaignMenu.ruleNames(state.campaign.rules()));
        showLobby(p,title,summary,state,buttons,leader,reopen);
    }

    private Button changeKit(ServerPlayer p, StarterKits.Kit kit, Runnable reopen) {
        return new Button(kit == null ? tr("select_kit") : tr("lobby.kit_value",kit.displayName()),
                () -> loadouts.open(p,0,reopen,reopen)).icon(kit == null ? Items.CHEST.getDefaultInstance() : LoadoutMenu.icon(kit));
    }

    private Button departureAction(ServerPlayer p, LobbyState offered, Runnable reopen, String theme) {
        var lobby = world.lobby;
        var id = p.getUUID();
        var kit = StarterKits.selected(p);
        if (!Hub.inCamp(p)) return new Button(tr("return_city"), () -> { world.toCity(p); reopen.run(); }).icon(Items.LODESTONE);
        if (kit == null) return changeKit(p,null,reopen);
        if (!lobby.leaderOf(id).equals(id)) {
            boolean ready = lobby.isReady(id);
            UUID leaderId = lobby.leaderOf(id);
            return new Button(tr(ready ? "unready" : "ready"), () -> {
                world.requireCity(p);
                var leader = p.level().getServer().getPlayerList().getPlayer(leaderId);
                if (leader != null && lobby.leaderOf(id).equals(leaderId) && lobby.isReady(id) == ready
                        && StarterKits.selected(p) == kit && CampaignMenu.settings(leader).equals(offered.campaign)
                        && CampaignMenu.opening(leader)==offered.opening) lobby.ready(id);
                reopen.run();
            }).icon(Items.DYE.pick(ready ? DyeColor.RED : DyeColor.LIME));
        }
        if (offered.peaceful) return new Button(tr("lobby.peaceful"),reopen).icon(Items.BARRIER).disabled();
        long waiting = offered.waiting();
        if (waiting > 0) return new Button(tr("lobby.waiting",waiting),reopen).icon(Items.CLOCK).disabled();
        var start = theme == null ? tr("start") : Component.translatable("endless.admin.start_test");
        return new Button(start, data -> {
            world.requireCity(p);
            if (!offered.equals(state(p))) { reopen.run(); return; }
            String input = data.getStringOr("seed","").strip();
            long seed;
            try {
                seed = input.isEmpty() ? p.getRandom().nextLong() : Long.parseLong(input);
            } catch (NumberFormatException ex) {
                throw new UiText.Failure("seed");
            }
            world.start(p,seed,theme);
        }).icon(ArsenalItems.TRAIL_SWORD.get());
    }

    private static Component name(ServerPlayer p, UUID id) {
        var other = p.level().getServer().getPlayerList().getPlayer(id);
        return other == null ? tr("offline_member") : Component.literal(other.getGameProfile().name());
    }

    private void party(ServerPlayer p, Entry entry) {
        world.idle(p);
        UUID id = p.getUUID();
        var lobby = world.lobby;
        var state = state(p);
        var buttons = new ArrayList<Button>();
        Runnable reopen = () -> party(p,entry);
        Runnable back = entry.partyFirst() || !Hub.inCamp(p) ? entry.exit() : () -> hall(p,entry);
        if (!state.grouped) {
            if (state.inviter != null) buttons.add(new Button(tr("join_party",name(p,state.inviter)), () -> {
                world.idle(p);
                if (state.inviter.equals(lobby.inviter(id))) lobby.join(id);
                reopen.run();
            }).icon(Items.GOAT_HORN).primary());
            var create = new Button(tr("create_party"), () -> { world.idle(p); lobby.create(id); reopen.run(); })
                    .icon(Items.BANNER.pick(DyeColor.WHITE));
            buttons.add(state.inviter == null ? create.primary() : create);
            buttons.add(inviteButton(p,reopen));
            buttons.add(new Button(tr("public_parties"), () -> partyList(p,"public_parties",lobby::leaders,0,(target,list) -> {
                world.idle(p); lobby.apply(id,target); list.run();
            },reopen)).icon(Items.SPYGLASS));
        } else {
            buttons.add(departureAction(p,state,reopen,null).primary());
            var kit = StarterKits.selected(p);
            if (kit != null && Hub.inCamp(p)) buttons.add(changeKit(p,kit,reopen));
            if (lobby.isLeader(id)) {
                if (state.members.size() < 4) buttons.add(inviteButton(p,reopen));
                if (state.requests > 0) buttons.add(new Button(tr("lobby.requests",state.requests),
                        () -> applications(p,0,reopen)).icon(Items.WRITABLE_BOOK));
                buttons.add(new Button(tr(state.published ? "make_private" : "publish"), () -> {
                    lobby.publish(id,!state.published); reopen.run();
                }).icon(Items.OAK_SIGN));
                if (state.members.size() > 1) buttons.add(new Button(tr("transfer"), () -> partyList(p,"transfer",
                        () -> lobby.members(id).stream().filter(member -> !member.equals(id)).toList(),0,(target,list) -> {
                            lobby.transfer(id,target); reopen.run();
                        },reopen)).icon(Items.NAME_TAG));
                buttons.add(new Button(tr("disband"), () -> dialogs.openSetup(p,tr("disband"),Component.empty(),List.of(
                        new Button(tr("confirm_disband"), () -> { world.idle(p); lobby.disband(id); reopen.run(); }).icon(Items.BARRIER),
                        back(reopen)),Component.empty())).icon(Items.BARRIER));
            }
            if (!lobby.isLeader(id) || state.members.size() > 1)
                buttons.add(new Button(tr("leave_party"), () -> { world.idle(p); lobby.leave(id); reopen.run(); }).icon(Items.OAK_DOOR));
        }
        if (Hub.inCamp(p)) buttons.add(new Button(tr("hall"), () -> hall(p,entry)).icon(ArsenalItems.TRAIL_SWORD.get()));
        if (back != CLOSE) buttons.add(back(back));
        showLobby(p,tr("party"),CampaignMenu.describe(state.campaign),state,buttons,state.grouped && lobby.isLeader(id) && Hub.inCamp(p),reopen);
    }

    private Button inviteButton(ServerPlayer p, Runnable back) {
        return new Button(tr("invite"), () -> invitations(p,back)).icon(Items.GOAT_HORN);
    }

    private void applications(ServerPlayer p, int page, Runnable back) {
        world.idle(p);
        var lobby = world.lobby;
        var id = p.getUUID();
        if (!lobby.isLeader(id)) { back.run(); return; }
        var pending = lobby.applicants(id);
        if (pending.isEmpty()) { back.run(); return; }
        int current = Math.clamp(page,0,(pending.size()-1)/4);
        var buttons = new ArrayList<Button>();
        for (var member : pending.stream().skip(current * 4L).limit(4).toList()) {
            for (boolean accept : List.of(true,false)) {
                buttons.add(new Button(tr(accept ? "lobby.accept_member" : "lobby.decline_member",name(p,member)), () -> {
                    world.idle(p);
                    if (lobby.applicants(id).contains(member)) lobby.decide(id,member,accept);
                    applications(p,current,back);
                }).icon(accept ? Items.EMERALD : Items.BARRIER));
            }
        }
        AdventureDialogs.paginate(buttons, current, Math.ceilDiv(pending.size(), 4), n -> applications(p, n, back));
        buttons.add(back(back));
        Runnable reopen = () -> applications(p,current,back);
        dialogs.openLobby(p,tr("applications"),List.of(),buttons,Component.empty(),reopen);
        watch(p,() -> !lobby.isLeader(id) || !pending.equals(lobby.applicants(id)),reopen);
    }

    private void invitations(ServerPlayer p, Runnable back) {
        var players = p.level().getServer().getPlayerList();
        var id = p.getUUID();
        Supplier<List<UUID>> candidates = () -> players.getPlayers().stream().filter(other -> !other.getUUID().equals(id)
                && !world.lobby.joined(other.getUUID()) && world.store.active(other.getUUID()) == null)
                .sorted(Comparator.comparing(other -> other.getGameProfile().name())).map(ServerPlayer::getUUID).toList();
        partyList(p,"invite",candidates,0,(targetId,list) -> {
            world.idle(p);
            var target = players.getPlayer(targetId);
            if (target == null || !candidates.get().contains(targetId)) { list.run(); return; }
            if (!world.lobby.joined(id)) world.lobby.create(id);
            world.lobby.invite(id,targetId);
            target.connection.send(new ClientboundSoundPacket(SoundEvents.NOTE_BLOCK_CHIME,SoundSource.PLAYERS,
                    target.getX(),target.getY(),target.getZ(),0.6f,1f,target.getRandom().nextLong()));
            list.run();
        },back);
    }

    private record Candidate(UUID id, Component label, boolean pending) {}

    private boolean mayChoose(ServerPlayer p, String title) {
        UUID id = p.getUUID();
        return switch (title) {
            case "public_parties" -> !world.lobby.joined(id);
            case "transfer" -> world.lobby.isLeader(id);
            default -> !world.lobby.joined(id) || world.lobby.isLeader(id) && world.lobby.members(id).size() < 4;
        };
    }

    private List<Candidate> candidates(ServerPlayer p, String title, List<UUID> ids) {
        return ids.stream().map(target -> {
            var label = name(p,target);
            boolean pending = false;
            if (title.equals("public_parties")) {
                pending = world.lobby.pending(p.getUUID(),target);
                label = pending ? tr("applied",label) : tr("lobby.public_party",label, world.lobby.members(target).size());
            } else if (title.equals("invite") && p.getUUID().equals(world.lobby.inviter(target))) {
                pending = true;
                label = tr("invited",label);
            }
            return new Candidate(target,label,pending);
        }).toList();
    }

    private void partyList(ServerPlayer p, String title, Supplier<List<UUID>> available, int page,
                           BiConsumer<UUID,Runnable> select, Runnable back) {
        world.idle(p);
        if (!mayChoose(p,title)) { back.run(); return; }
        var rows = candidates(p,title,available.get());
        int current = Math.clamp(page,0,Math.max(0,(rows.size()-1)/8));
        Runnable list = () -> partyList(p,title,available,current,select,back);
        var buttons = new ArrayList<Button>();
        for (var row : rows.stream().skip(current*8L).limit(8).toList()) {
            var candidate = new Button(row.label, () -> {
                if (!mayChoose(p,title) || !available.get().contains(row.id)) { list.run(); return; }
                select.accept(row.id,list);
            }).icon(Items.PLAYER_HEAD);
            buttons.add(row.pending ? candidate.disabled() : candidate);
        }
        AdventureDialogs.paginate(buttons, current, Math.ceilDiv(rows.size(), 8), n -> partyList(p, title, available, n, select, back));
        buttons.add(back(back));
        List<Line> body = rows.isEmpty() ? List.of(new Line(tr("empty_list"))) : List.of();
        dialogs.openLobby(p,tr(title),body,buttons,Component.empty(),list);
        watch(p,() -> !mayChoose(p,title) || !rows.equals(candidates(p,title,available.get())),list);
    }

    void travel(ServerPlayer p) { travel(p,CLOSE); }
    private void travel(ServerPlayer p, Runnable back) { var run=world.requireRun(p); travel(p,(run.depth()-run.firstMapDepth())/8,back); }
    private void travel(ServerPlayer p, int page, Runnable back) {
        var run = world.requireRun(p);
        var buttons = new ArrayList<Button>();
        if (run.cleared() && !run.down().contains(p.getUUID())) {
            for (int i = run.firstMapDepth()+page*8; i <= run.depth() && i < run.firstMapDepth()+(page+1)*8; i++) {
                int depth = i;
                buttons.add(new Button(tr("route_room",run.stageAt(i),UiText.stageTheme(run.themeAt(i))), () -> world.visit(p,depth)));
            }
            AdventureDialogs.paginate(buttons, page, (run.depth()-run.firstMapDepth()) / 8 + 1, n -> travel(p, n, back));
        }
        buttons.add(new Button(tr("extract"), () -> confirmLeave(p,() -> travel(p,page,back))));
        if (back != CLOSE) buttons.add(back(back));
        dialogs.open(p,tr("route"),run.cleared() ? Component.empty() : UiText.stageTheme(run.themeAt(run.depth())),buttons);
    }

    private void confirmLeave(ServerPlayer p, Runnable back) {
        var run = world.requireRun(p);
        dialogs.open(p,tr("extract"),tr("gold_balance",DungeonCoins.count(p)),List.of(
                new Button(tr("extract_confirm"), () -> world.leave(p)),new Button(tr("continue"),back).back()));
    }

    void settlement(ServerPlayer p) { ProgressMenu.last(p,dialogs,CLOSE); }
}
