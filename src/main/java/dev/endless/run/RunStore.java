package dev.endless.run;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

/** One instance per loaded world, owned by its server thread. */
public final class RunStore {
    private static final Gson GSON = new Gson();
    private static final int FORMAT = 2;
    /** Depth of the final room in a pre-campaign save. */
    public static final int LAST_DEPTH = 3;
    public static final int TALENT_POINT_LIMIT = 100;
    private final Path file;
    private State state;

    private record State(int format, int lastSlot, Map<Integer, Run> runs,
                         @SerializedName(value = "earnedEmeralds", alternate = "essence") Map<UUID, Long> earnedEmeralds,
                         Map<UUID, Map<String, Integer>> talents, Map<UUID, Receipt> receipts) {
        State {
            if (talents == null) talents = Map.of(); // Existing saves predate talent research.
            receipts = receipts == null ? Map.of() : Map.copyOf(receipts);
        }
    }
    private record Purchase(int depth, String offer) {}
    public record Receipt(int slot, int stage, int depth, int gold, String result, long endedAt, String ending, int completedRooms) {
        public Receipt {
            if (ending == null) ending = "";
            // Old receipts have no record of skipped rooms. Only the final boss is certain in a victory.
            if (completedRooms == 0 && "胜利".equals(result)) completedRooms = 1;
        }
    }
    private record Member(int gold, int claimedRooms, boolean down, Set<Purchase> purchases, Set<Integer> claims) {
        Member {
            purchases = purchases == null ? Set.of() : Set.copyOf(purchases);
            if (claims == null) {
                var old = new HashSet<Integer>();
                for (int i = 0; i <= LAST_DEPTH; i++) if ((claimedRooms & (1 << i)) != 0) old.add(i);
                claims = Set.copyOf(old);
            } else claims = Set.copyOf(claims);
            claimedRooms = 0;
        }
        Member withDown(boolean value) { return new Member(gold, 0, value, purchases, claims); }
    }

    /** Published snapshots never change. Read a new snapshot after each command. */
    public static final class Run {
        private final int slot;
        private final long seed;
        private final ArrayList<String> route;
        private final LinkedHashMap<UUID, Member> party;
        private final RouteRules.Plan rules;
        private final Campaign campaign;
        private final List<UUID> initialRoster;
        // Keep old encounter and loot addresses out of the new map history.
        private final int firstMapDepth;
        private final int firstMapStage;
        // Existing runs have already advertised their two exits. Pin the available
        // themes for the whole expedition, including when revisiting older stages.
        private final int themeCount;
        private int lives;
        private boolean cleared;

        private Run(int slot, long seed, List<UUID> members, int difficultyModifier, RouteRules.Plan rules, Campaign campaign) {
            this.slot = slot;
            this.seed = seed;
            this.rules = rules;
            this.campaign = campaign;
            firstMapDepth = 0;
            firstMapStage = 1;
            themeCount = Campaign.Opening.THEMES.size();
            initialRoster = List.copyOf(members);
            route = new ArrayList<>();
            this.party = new LinkedHashMap<>();
            for (UUID id : members) party.put(id, new Member(0, 0, false, Set.of(), Set.of()));
            lives = DifficultyScaling.startingLives(members.size(), difficultyModifier);
        }

        private Run(Run original) {
            slot = original.slot;
            seed = original.seed;
            rules = original.rules;
            campaign = original.campaign;
            firstMapDepth = original.firstMapDepth;
            firstMapStage = original.firstMapStage;
            themeCount = original.themeCount;
            initialRoster = original.initialRoster;
            route = new ArrayList<>(original.route);
            party = new LinkedHashMap<>(original.party);
            lives = original.lives;
            cleared = original.cleared;
        }

        public int slot() { return slot; }
        public long seed() { return seed; }
        public int firstMapDepth() { return firstMapDepth; }
        public int depth() { return firstMapDepth + route.size() - 1; }
        public boolean visited(int depth) { return depth >= firstMapDepth && depth <= depth(); }
        public boolean cleared() { return cleared; }
        public int completedRooms() { return stage() - (cleared ? 0 : 1); }
        public int lives() { return lives; }
        private Receipt receipt(UUID player, String result) {
            return new Receipt(slot, stage(), depth(), gold(player), result, System.currentTimeMillis(), "", completedRooms());
        }
        public List<UUID> members() { return List.copyOf(party.keySet()); }
        public int gold(UUID player) { return party.get(player).gold(); }
        public int teamIndex(UUID player) { return initialRoster == null ? members().indexOf(player) : initialRoster.indexOf(player); }
        public int initialPartySize() { return initialRoster==null ? party.size() : initialRoster.size(); }
        public boolean campaignRun() { return campaign != null; }
        public int stageAt(int depth) { return firstMapStage + depth - firstMapDepth; }
        public int stage() { return stageAt(depth()); }
        public int tierAt(int depth) {
            int completed = Math.clamp(stageAt(depth)-1,0,10);
            return Math.min(10, 1 + (mode().equals("boss_rush") ? completed : (int)(completed * 1.875)));
        }
        public int stages() { return campaign == null ? 1 : mode().equals("endless") ? Integer.MAX_VALUE : campaign.stages(); }
        public boolean finalRoom(int depth) { return !mode().equals("endless") && stageAt(depth) == stages(); }
        public int difficulty() { return campaign == null ? 1 : campaign.difficulty(); }
        public String mode() { return campaign == null ? "standard" : campaign.mode(); }
        public boolean rule(String id) { return campaign != null && campaign.rules().contains(id); }
        public List<String> modifiers() { return campaign == null ? List.of() : campaign.rules(); }
        public String weaponFamily() { return campaign == null ? "sword" : campaign.weaponFamily(); }
        public boolean unanimous() { return campaign == null || campaign.unanimous(); }
        public String themeAt(int depth) { return route.get(depth - firstMapDepth); }

        private List<String> destinations(int depth) {
            int count=themeCount==0?3:Math.clamp(themeCount,3,Campaign.Opening.THEMES.size());
            var choices = new ArrayList<>(Campaign.Opening.THEMES.subList(0,count));
            choices.remove(themeAt(depth));
            var rng = new SplittableRandom(seed ^ (0x6a09e667f3bcc909L * stageAt(depth)));
            while (choices.size()>2) choices.remove(rng.nextInt(choices.size()));
            if (rng.nextBoolean()) java.util.Collections.reverse(choices);
            return List.copyOf(choices);
        }

        public boolean claimed(UUID player, int depth) {
            return depth >= 0 && depth <= depth() && party.get(player).claims().contains(depth);
        }
        public boolean purchased(UUID player, int depth, String offerKey) {
            return party.get(player).purchases().contains(new Purchase(depth, offerKey));
        }

        public Set<UUID> down() {
            Set<UUID> result = new HashSet<>();
            party.forEach((id, member) -> {
                if (member.down()) result.add(id);
            });
            return Set.copyOf(result);
        }

        public List<String> options() {
            if (!cleared || finalRoom(depth())) return List.of();
            return destinations(depth());
        }

        public List<String> signExits(int depth) {
            if (depth == depth()) return options();
            String next = themeAt(depth+1);
            return destinations(depth).stream().map(theme -> next.equals(theme) ? theme : "").toList();
        }

        private void raiseParty() {
            party.replaceAll((id, member) -> member.withDown(false));
        }
    }

    public RunStore(Path saveFile) throws IOException {
        file = saveFile.toAbsolutePath();
        if (Files.notExists(file)) {
            state = new State(FORMAT, 0, Map.of(), Map.of(), Map.of(), Map.of());
            return;
        }
        boolean upgraded;
        try (Reader reader = Files.newBufferedReader(file)) {
            var json = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
            upgraded = json.get("format").getAsInt() == 1;
            if (upgraded) {
                for (var entry : json.getAsJsonObject("runs").entrySet()) upgrade(entry.getValue().getAsJsonObject());
                json.addProperty("format",FORMAT);
            }
            state = GSON.fromJson(json, State.class);
            validate(state);
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException | NullPointerException e) {
            throw new IOException("Invalid Endless World save: " + file, e);
        }
        if (upgraded) {
            var backup = file.resolveSibling(file.getFileName()+".before-maps");
            if (Files.notExists(backup)) Files.copy(file,backup);
            save(state);
        }
    }

    private static void upgrade(com.google.gson.JsonObject run) throws IOException {
        var old = run.getAsJsonArray("route");
        if (old.isEmpty()) throw new IOException("Missing legacy route");
        var campaign = run.getAsJsonObject("campaign");
        boolean open = run.has("openForest") && run.get("openForest").getAsBoolean();
        int span = campaign == null ? 4 : "boss_rush".equals(campaign.get("mode").getAsString()) ? 1
                : run.has("gates") ? 15 : campaign.get("rooms").getAsInt();
        if (span < 1) throw new IOException("Invalid legacy stage length");
        int stage = 1 + (old.size()-1 + (open ? span-1 : 0)) / span;
        var themes = run.getAsJsonObject("stageThemes");
        String theme = themes == null || !themes.has(""+stage) ? "forest" : themes.get(""+stage).getAsString();
        if (!Campaign.Opening.THEMES.contains(theme)) theme = switch(theme) {
            case "frost" -> "snow_mirror";
            case "ember", "ruins" -> "deep_mine";
            default -> "forest";
        };
        boolean keepMap = open && old.size()==1;
        boolean finishedBoss = old.get(old.size()-1).getAsString().equals("boss") && run.get("cleared").getAsBoolean();
        // A completed boss keeps its personal reward address. Other legacy rooms get a fresh map.
        run.addProperty("firstMapDepth",keepMap ? 0 : old.size() - (finishedBoss ? 1 : 0));
        run.addProperty("firstMapStage",stage);
        run.addProperty("cleared",finishedBoss);
        run.add("route",GSON.toJsonTree(List.of(theme)));
    }

    private static void validate(State loaded) throws IOException {
        if (loaded == null || loaded.format() != FORMAT || loaded.lastSlot() < 0
                || loaded.runs() == null || loaded.earnedEmeralds() == null) {
            throw new IOException("Unsupported or incomplete Endless World save");
        }
        Set<UUID> participants = new HashSet<>();
        for (var entry : loaded.runs().entrySet()) {
            Run run = entry.getValue();
            if (run.slot != entry.getKey() || run.slot < 1 || run.slot > loaded.lastSlot()
                    || run.party.isEmpty() || run.party.size() > 4 || run.lives < 0 || run.lives > 10
                    || run.firstMapStage < 1 || run.firstMapDepth < 0 || run.route.isEmpty() || run.stage() > run.stages()
                    || !Campaign.Opening.THEMES.containsAll(run.route)
                    || run.campaign != null && (run.rules == null || run.initialRoster == null || !run.initialRoster.containsAll(run.party.keySet()))) {
                throw new IOException("Invalid saved run " + entry.getKey());
            }
            for (int i=1;i<run.route.size();i++) {
                if (run.route.get(i).equals(run.route.get(i-1))) throw new IOException("Repeated map in run " + run.slot);
            }
            for (var participant : run.party.entrySet()) {
                Member member = participant.getValue();
                int clearCount = run.depth() + (run.cleared ? 1 : 0);
                if (participant.getKey() == null || !participants.add(participant.getKey())
                        || member.gold() < 0 || member.claims().stream().anyMatch(i -> i < 0 || i >= clearCount)) {
                    throw new IOException("Invalid member in run " + run.slot);
                }
                for (var purchase : member.purchases()) {
                    if (purchase.depth() < 0 || purchase.depth() > run.depth()
                            || purchase.offer() == null || purchase.offer().isBlank()) throw new IOException("Invalid shop purchase");
                }
            }
        }
        if (loaded.earnedEmeralds().containsKey(null) || loaded.earnedEmeralds().values().stream().anyMatch(v -> v == null || v < 0)) {
            throw new IOException("Invalid emerald earnings");
        }
        for (var account : loaded.talents().entrySet()) {
            var ranks = account.getValue();
            if (account.getKey() == null || ranks == null || ranks.entrySet().stream().anyMatch(node ->
                    node.getKey() == null || node.getKey().isBlank() || node.getValue() == null || node.getValue() < 1)
                    || ranks.values().stream().mapToLong(Integer::longValue).sum() > TALENT_POINT_LIMIT) {
                throw new IOException("Invalid talent ranks");
            }
        }
    }

    public List<Run> runs() { return List.copyOf(state.runs().values()); }
    public long earnedEmeralds(UUID player) { return state.earnedEmeralds().getOrDefault(player, 0L); }
    public Receipt lastReceipt(UUID player) { return state.receipts().get(player); }
    public Map<String, Integer> legacyTalentRanks(UUID player) {
        return Map.copyOf(state.talents().getOrDefault(player, Map.of()));
    }

    public Run active(UUID player) {
        for (Run run : state.runs().values()) {
            if (run.party.containsKey(player)) return run;
        }
        return null;
    }

    private Run requireRun(UUID player) {
        Run run = active(player);
        if (run == null) throw new IllegalStateException("Player is not in an adventure");
        return run;
    }

    public Run start(List<UUID> members, long seed, Campaign campaign, RouteRules.Plan rules) {
        return start(members,seed,campaign,rules,Campaign.Opening.FOREST);
    }

    public Run startSingleStage(List<UUID> members, long seed, Campaign settings, RouteRules.Plan rules, String theme) {
        var test = new Campaign(settings.pace(), 1, settings.difficulty(), "standard", settings.rules(),
                settings.weaponFamily(), settings.unanimous());
        return start(members, seed, test, rules, Campaign.Opening.forTheme(theme));
    }

    public Run start(List<UUID> members, long seed, Campaign settings, RouteRules.Plan rules, Campaign.Opening opening) {
        Campaign campaign = settings.resolve(seed);
        members = List.copyOf(members);
        if (members.isEmpty() || members.size() > 4 || new HashSet<>(members).size() != members.size()) {
            throw new IllegalArgumentException("A party requires one to four distinct players");
        }
        if (members.stream().anyMatch(id -> active(id) != null)) throw new IllegalStateException("Player already in adventure");
        Run run = new Run(Math.incrementExact(state.lastSlot()), seed, members, campaign.lifePenalty(), java.util.Objects.requireNonNull(rules), campaign);
        run.route.add(opening.theme);
        commit(run, state.earnedEmeralds());
        return run;
    }

    public void clear(UUID player) {
        Run current = requireRun(player);
        if (current.cleared()) return;
        Run run = new Run(current);
        run.cleared = true;
        run.raiseParty();
        commit(run, state.earnedEmeralds());
    }

    /** Roll only. The personal chest snapshot owns both the loot and the coins. */
    public int roomGold(UUID player, int depth) {
        Run current = requireRun(player);
        if (!current.visited(depth) || (depth == current.depth() && !current.cleared())) {
            throw new IllegalStateException("Room has not been cleared");
        }
        Member member = current.party.get(player);
        if (member.claims().contains(depth)) return 0;
        long personal = current.campaignRun() ? current.teamIndex(player) : player.getMostSignificantBits() ^ player.getLeastSignificantBits();
        long roll = current.seed ^ personal
                ^ (0x9e3779b97f4a7c15L * current.route.subList(0, depth - current.firstMapDepth + 1).hashCode());
        var random = new SplittableRandom(roll);
        int amount;
        if (current.rules != null) {
            amount = current.rules.gold().get("boss").roll(random);
            if (current.campaignRun()) {
                double multiplier = 1 + Math.min(current.stageAt(depth) - 1, 20) * .12 + DifficultyScaling.coinBonus(current.difficulty()) + current.modifiers().size() * .15;
                amount = (int) Math.min(Integer.MAX_VALUE, Math.round(amount * multiplier));
            }
        } else {
            amount = 12 + random.nextInt(3);
        }
        return amount;
    }

    public void advance(UUID player, int option) {
        Run current = requireRun(player);
        List<String> options = current.options();
        if (option < 0 || option >= options.size()) throw new IllegalStateException("Route is unavailable");
        Run run = new Run(current);
        run.route.add(options.get(option));
        run.cleared = false;
        commit(run, state.earnedEmeralds());
    }

    public void down(UUID player) {
        Run current = requireRun(player);
        Member member = current.party.get(player);
        if (member.down()) return;
        Run run = new Run(current);
        run.party.put(player, member.withDown(true));
        commit(run, state.earnedEmeralds());
    }

    public boolean rescue(UUID player, UUID target) {
        Run current = requireRun(player);
        if (current.down().contains(player) || !current.down().contains(target)) return false;
        Run run = new Run(current);
        run.party.put(target, run.party.get(target).withDown(false));
        commit(run, state.earnedEmeralds());
        return true;
    }

    public void setLegacyRemainder(UUID player, int units) {
        Run run = new Run(requireRun(player));
        Member member = run.party.get(player);
        if (units < 0 || units > member.gold()) throw new IllegalArgumentException("Invalid legacy balance");
        run.party.put(player, new Member(units, 0, member.down(), member.purchases(), member.claims()));
        commit(run, state.earnedEmeralds());
    }

    /** Caller detects a wipe among online members before spending one shared life. */
    public boolean revive(UUID player) {
        Run current = requireRun(player);
        if (current.lives == 0 || current.down().isEmpty()) return false;
        Run run = new Run(current);
        run.lives--;
        run.raiseParty();
        commit(run, state.earnedEmeralds());
        return true;
    }

    public void leave(UUID player) {
        Run current = active(player);
        if (current == null) return;
        Run run = new Run(current);
        Map<UUID, Long> balances = new HashMap<>(state.earnedEmeralds());
        var receipts = new HashMap<>(state.receipts());
        receipts.put(player, run.receipt(player, run.finalRoom(run.depth()) && run.cleared() ? "胜利" : "撤离"));
        settle(balances, player, run.party.remove(player));
        commit(run, balances, receipts);
    }

    public void finish(UUID player, boolean victory) {
        Run current = active(player);
        if (current == null) return;
        if (victory && (!current.finalRoom(current.depth()) || !current.cleared())) {
            throw new IllegalStateException("Boss has not been defeated");
        }
        Run run = new Run(current);
        Map<UUID, Long> balances = new HashMap<>(state.earnedEmeralds());
        var receipts = new HashMap<>(state.receipts());
        run.party.forEach((id, member) -> {
            settle(balances, id, member);
            receipts.put(id, run.receipt(id, victory ? "胜利" : "失败"));
        });
        run.party.clear();
        commit(run, balances, receipts);
    }

    private static void settle(Map<UUID, Long> balances, UUID id, Member member) {
        if (member.gold() > 0) balances.merge(id, (long) member.gold(), Math::addExact);
    }

    private void commit(Run updated, Map<UUID, Long> balances) {
        commit(updated, balances, state.receipts());
    }
    private void commit(Run updated, Map<UUID, Long> balances, Map<UUID, Receipt> receipts) {
        Map<Integer, Run> runs = new HashMap<>(state.runs());
        if (updated.party.isEmpty()) runs.remove(updated.slot());
        else runs.put(updated.slot(), updated);
        commit(new State(FORMAT, Math.max(state.lastSlot(), updated.slot()), runs, balances, state.talents(), receipts));
    }

    private void commit(State next) {
        try {
            save(next);
        } catch (IOException error) {
            throw new UncheckedIOException("Could not save adventure state: " + file, error);
        }
        state = next;
    }

    private void save(State next) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), ".endless-", ".tmp");
        try {
            ByteBuffer data = StandardCharsets.UTF_8.encode(GSON.toJson(next));
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                while (data.hasRemaining()) channel.write(data);
                channel.force(true);
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
