package dev.endless;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The lobby exists only while players are preparing. The run owns its own roster after launch. */
final class PartyLobby {
    private static final class Party {
        final List<UUID> members = new ArrayList<>();
        final Set<UUID> ready = new HashSet<>();
        final Set<UUID> applicants = new java.util.LinkedHashSet<>();
        boolean published;
        boolean ledBy(UUID id) { return members.getFirst().equals(id); }
    }

    private final Map<UUID, Party> membership = new HashMap<>();
    private final Map<UUID, Party> invites = new HashMap<>();

    boolean joined(UUID id) { return membership.containsKey(id); }
    UUID leaderOf(UUID id) { return joined(id) ? membership.get(id).members.getFirst() : id; }
    boolean isLeader(UUID id) { return joined(id) && membership.get(id).ledBy(id); }
    boolean isReady(UUID id) { return joined(id) && membership.get(id).ready.contains(id); }
    void unready(UUID id) {
        if (joined(id)) membership.get(id).ready.remove(id);
    }
    UUID inviter(UUID id) {
        var party = invites.get(id);
        return party == null ? null : party.members.getFirst();
    }

    void create(UUID leader) {
        if (membership.containsKey(leader)) throw new IllegalStateException("已在队伍中");
        var party = new Party();
        party.members.add(leader);
        membership.put(leader, party);
        invites.remove(leader);
        forgetApplications(leader);
    }

    void invite(UUID leader, UUID target) {
        var party = membership.get(leader);
        if (party == null || !party.ledBy(leader)) throw new IllegalStateException("需要担任队长");
        if (party.members.size() >= 4) throw new IllegalStateException("队伍已满");
        if (membership.containsKey(target)) throw new IllegalStateException("对方已在队伍中");
        invites.put(target, party);
    }

    void join(UUID id) {
        var party = invites.get(id);
        if (party == null) throw new IllegalStateException("没有待接受的邀请");
        if (membership.containsKey(id) || party.members.size() >= 4) throw new IllegalStateException("无法加入该队伍");
        admit(party, id);
    }

    private void admit(Party party, UUID id) {
        party.members.add(id);
        party.ready.clear();
        membership.put(id, party);
        invites.remove(id);
        forgetApplications(id);
    }

    private void forgetApplications(UUID id) {
        membership.values().forEach(party -> party.applicants.remove(id));
    }

    private Party led(UUID leader) {
        if (!isLeader(leader)) throw new IllegalStateException("需要担任队长");
        return membership.get(leader);
    }

    List<UUID> leaders() {
        return membership.entrySet().stream().filter(e -> e.getValue().published && e.getValue().ledBy(e.getKey())
                && e.getValue().members.size() < 4).map(Map.Entry::getKey).sorted().toList();
    }

    boolean published(UUID leader) { return led(leader).published; }
    void publish(UUID leader, boolean visible) {
        var party = led(leader);
        party.published = visible;
        if (!visible) party.applicants.clear();
    }
    List<UUID> applicants(UUID leader) { return List.copyOf(led(leader).applicants); }
    List<UUID> members(UUID leader) { return List.copyOf(led(leader).members); }
    void apply(UUID applicant, UUID leader) {
        if (joined(applicant) || !leaders().contains(leader)) throw new IllegalStateException("该队伍当前无法申请");
        led(leader).applicants.add(applicant);
    }
    boolean pending(UUID applicant, UUID leader) { return led(leader).applicants.contains(applicant); }
    void decide(UUID leader, UUID applicant, boolean accept) {
        var party = led(leader);
        if (!party.applicants.remove(applicant)) throw new IllegalStateException("申请已变更");
        if (!accept) return;
        if (joined(applicant) || party.members.size() >= 4) throw new IllegalStateException("当前无法加入");
        admit(party, applicant);
    }
    void transfer(UUID leader, UUID next) {
        var party = led(leader);
        if (!party.members.remove(next)) throw new IllegalStateException("队员已离开");
        party.members.addFirst(next);
        party.ready.clear();
    }
    void disband(UUID leader) {
        var party = led(leader);
        invites.values().removeIf(invited -> invited == party);
        party.members.forEach(membership::remove);
        party.applicants.clear();
    }

    boolean ready(UUID id) {
        var party = membership.get(id);
        if (party == null) throw new IllegalStateException("尚未组队");
        if (party.ready.remove(id)) return false;
        party.ready.add(id);
        return true;
    }

    List<UUID> startRoster(UUID id) {
        var party = membership.get(id);
        if (party == null) return List.of(id);
        if (!party.ledBy(id)) throw new IllegalStateException("需要由队长开始冒险");
        for (UUID member : party.members) {
            if (!member.equals(id) && !party.ready.contains(member)) throw new IllegalStateException("还有队员未准备");
        }
        return List.copyOf(party.members);
    }

    String status(UUID id, java.util.function.Function<UUID, String> name) {
        var party = membership.get(id);
        if (party == null) return "单人";
        return String.join("、", party.members.stream().map(member -> name.apply(member) +
                (party.ledBy(member) ? "（队长）" : party.ready.contains(member) ? "（已准备）" : "（未准备）")).toList());
    }

    void leave(UUID id) {
        forgetApplications(id);
        invites.remove(id);
        var party = membership.remove(id);
        if (party == null) return;
        if (party.ledBy(id)) invites.values().removeIf(invited -> invited == party);
        party.members.remove(id);
        party.ready.clear();
    }
}
