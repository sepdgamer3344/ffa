package dev.shivaji.ffa;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.*;

/** In-memory parties and expiring invitations; methods are called on the server thread. */
public final class PartyManager {
    private static final long INVITE_LIFETIME_MILLIS = 60_000L;
    private final FFAPlugin plugin;
    private final Map<UUID, UUID> partyByMember = new HashMap<>();
    private final Map<UUID, Set<UUID>> membersByLeader = new HashMap<>();
    private final Map<UUID, List<Invite>> invitesByTarget = new HashMap<>();

    public PartyManager(FFAPlugin plugin) {
        if (plugin == null) throw new IllegalArgumentException("plugin cannot be null");
        this.plugin = plugin;
    }

    public UUID partyOf(UUID player) { checkThread(); return partyByMember.get(player); }
    public UUID leader(UUID member) { checkThread(); return partyByMember.get(member); }
    public Set<UUID> members(UUID player) {
        checkThread();
        UUID leader = partyByMember.get(player);
        Set<UUID> members = leader == null ? null : membersByLeader.get(leader);
        return members == null ? Set.of() : Collections.unmodifiableSet(new HashSet<>(members));
    }

    public boolean create(Player leader) {
        checkThread();
        if (leader == null || !leader.isOnline()) return false;
        UUID id = leader.getUniqueId();
        if (isBlocked(leader) || plugin.duels().isQueued(leader)) { leader.sendMessage("§cLeave FFA, duels, and queues before creating a party."); return false; }
        if (partyByMember.containsKey(id)) { leader.sendMessage("§cYou are already in a party."); return false; }
        Set<UUID> group = new LinkedHashSet<>();
        group.add(id);
        partyByMember.put(id, id);
        membersByLeader.put(id, group);
        refreshHotbar(leader);
        leader.sendMessage("§aParty created. Invite a player with §f/party invite <player>§a.");
        return true;
    }

    public boolean invite(Player leader, Player target) {
        checkThread();
        if (leader == null || target == null || !leader.isOnline() || !target.isOnline() || leader.equals(target)) {
            if (leader != null) leader.sendMessage("§cThat player cannot be invited.");
            return false;
        }
        if (isBlocked(leader) || isBlocked(target) || plugin.duels().isQueued(leader) || plugin.duels().isQueued(target)) {
            leader.sendMessage("§cPlayers in FFA, duels, or queues cannot manage party invitations.");
            return false;
        }
        UUID leaderId = leader.getUniqueId(), targetId = target.getUniqueId();
        UUID existingLeader = partyByMember.get(leaderId);
        if (existingLeader != null && !existingLeader.equals(leaderId)) { leader.sendMessage("§cOnly the party leader can invite players."); return false; }
        if (partyByMember.containsKey(targetId)) { leader.sendMessage("§cThat player is already in a party."); return false; }
        Set<UUID> currentParty = membersByLeader.get(leaderId);
        if (currentParty != null && isPartyQueuedOrPlaying(currentParty)) { leader.sendMessage("§cYour party has a queued or active player and cannot be changed right now."); return false; }
        int size = currentParty == null ? 1 : currentParty.size();
        int limit = plugin.duels().maxPartySize(leader);
        if (limit > 0 && size >= limit) { leader.sendMessage("§cYour party has reached its configured size limit of " + limit + "."); return false; }

        List<Invite> pending = invitesByTarget.computeIfAbsent(targetId, ignored -> new ArrayList<>());
        pending.removeIf(invite -> invite.expiresAt <= System.currentTimeMillis() || invite.leader.equals(leaderId));
        pending.add(new Invite(leaderId, System.currentTimeMillis() + INVITE_LIFETIME_MILLIS));
        refreshHotbar(target);
        leader.sendMessage("§aParty invitation sent to §f" + target.getName() + "§a.");
        target.sendMessage("§a" + leader.getName() + " invited you to their party. Click the Party Invites item or use §f/party accept§a within 60 seconds.");
        return true;
    }

    public boolean accept(Player target) {
        List<InviteInfo> pending = pendingInvites(target == null ? null : target.getUniqueId());
        if (pending.isEmpty()) { if (target != null) target.sendMessage("§cYou have no active party invitations."); return false; }
        return accept(target, pending.get(pending.size() - 1).leader());
    }

    public boolean accept(Player target, UUID leaderId) {
        checkThread();
        if (target == null || !target.isOnline() || leaderId == null) return false;
        UUID targetId = target.getUniqueId();
        Invite invite = findInvite(targetId, leaderId);
        if (invite == null) { target.sendMessage("§cThat party invitation has expired or is no longer available."); return false; }
        if (isBlocked(target) || plugin.duels().isQueued(target)) { target.sendMessage("§cLeave FFA, duels, and queues before joining a party."); return false; }
        Player leader = Bukkit.getPlayer(leaderId);
        UUID currentLeader = partyByMember.get(leaderId);
        if (leader == null || !leader.isOnline() || isBlocked(leader) || plugin.duels().isQueued(leader)
                || currentLeader != null && !currentLeader.equals(leaderId)) {
            removeInvite(targetId, invite);
            target.sendMessage("§cThat party invitation is no longer valid.");
            return false;
        }
        Set<UUID> existingParty = membersByLeader.get(leaderId);
        if (existingParty != null && isPartyQueuedOrPlaying(existingParty)) { target.sendMessage("§cThat party has a queued or active player and cannot be changed right now."); return false; }
        if (partyByMember.containsKey(targetId)) { target.sendMessage("§cLeave your current party first."); return false; }
        Set<UUID> party = membersByLeader.computeIfAbsent(leaderId, id -> {
            Set<UUID> created = new LinkedHashSet<>();
            created.add(id);
            partyByMember.put(id, id);
            return created;
        });
        int limit = plugin.duels().maxPartySize(leader);
        if (limit > 0 && party.size() >= limit) { target.sendMessage("§cThat party has reached its size limit."); return false; }
        party.add(targetId);
        partyByMember.put(targetId, leaderId);
        invitesByTarget.remove(targetId);
        target.sendMessage("§aYou joined §f" + leader.getName() + "§a's party.");
        leader.sendMessage("§a" + target.getName() + " joined your party.");
        refreshHotbar(target);
        refreshHotbar(leader);
        return true;
    }

    public List<InviteInfo> pendingInvites(UUID target) {
        checkThread();
        if (target == null) return List.of();
        List<Invite> invites = invitesByTarget.get(target);
        if (invites == null) return List.of();
        invites.removeIf(invite -> invite.expiresAt <= System.currentTimeMillis());
        if (invites.isEmpty()) { invitesByTarget.remove(target); return List.of(); }
        return invites.stream().map(invite -> new InviteInfo(invite.leader, invite.expiresAt)).toList();
    }

    public boolean kick(Player leader, UUID targetId) {
        checkThread();
        if (leader == null || !leader.isOnline() || targetId == null) return false;
        UUID leaderId = leader.getUniqueId();
        Set<UUID> party = membersByLeader.get(leaderId);
        if (party == null || !partyByMember.getOrDefault(leaderId, new UUID(0, 0)).equals(leaderId)) {
            leader.sendMessage("§cOnly a party leader can kick members."); return false;
        }
        if (isPartyQueuedOrPlaying(party)) { leader.sendMessage("§cCancel the party queue or finish the duel before changing party members."); return false; }
        if (targetId.equals(leaderId) || !party.remove(targetId)) { leader.sendMessage("§cChoose another member of your party to kick."); return false; }
        partyByMember.remove(targetId);
        Player target = Bukkit.getPlayer(targetId);
        if (target != null) { target.sendMessage("§cYou were removed from the party."); refreshHotbar(target); }
        leader.sendMessage("§eParty member removed.");
        refreshHotbar(leader);
        return true;
    }

    public boolean leave(Player member) {
        checkThread();
        if (member == null) return false;
        UUID memberId = member.getUniqueId(), leaderId = partyByMember.get(memberId);
        if (leaderId == null) { member.sendMessage("§cYou are not in a party."); return false; }
        Set<UUID> party = membersByLeader.get(leaderId);
        if (party != null && isPartyQueuedOrPlaying(party)) { member.sendMessage("§cCancel the party queue or finish the duel before leaving or disbanding."); return false; }
        if (memberId.equals(leaderId)) {
            disband(leaderId);
            member.sendMessage("§eYour party has been disbanded.");
            refreshHotbar(member);
            return true;
        }
        if (party != null) party.remove(memberId);
        partyByMember.remove(memberId);
        member.sendMessage("§eYou left the party.");
        Player leader = Bukkit.getPlayer(leaderId);
        if (leader != null) { leader.sendMessage("§e" + member.getName() + " left your party."); refreshHotbar(leader); }
        refreshHotbar(member);
        return true;
    }

    public void disband(UUID leaderId) {
        checkThread();
        if (leaderId == null) return;
        Set<UUID> party = membersByLeader.remove(leaderId);
        if (party != null) for (UUID memberId : party) {
            partyByMember.remove(memberId);
            Player member = Bukkit.getPlayer(memberId);
            if (member != null) refreshHotbar(member);
        }
        removeInvitesFromLeader(leaderId, null);
    }

    public boolean hasInvite(UUID target) { return !pendingInvites(target).isEmpty(); }

    public void handleQuit(Player player) {
        checkThread();
        if (player == null) return;
        UUID id = player.getUniqueId();
        invitesByTarget.remove(id);
        UUID leaderId = partyByMember.get(id);
        if (leaderId != null) {
            if (id.equals(leaderId)) disband(id);
            else {
                partyByMember.remove(id);
                Set<UUID> party = membersByLeader.get(leaderId);
                if (party != null) party.remove(id);
                Player leader = Bukkit.getPlayer(leaderId);
                if (leader != null) refreshHotbar(leader);
            }
        }
        removeInvitesFromLeader(id, null);
    }

    private Invite findInvite(UUID target, UUID leader) {
        List<Invite> invites = invitesByTarget.get(target);
        if (invites == null) return null;
        invites.removeIf(invite -> invite.expiresAt <= System.currentTimeMillis());
        return invites.stream().filter(invite -> invite.leader.equals(leader)).findFirst().orElse(null);
    }
    private void removeInvite(UUID target, Invite invite) {
        List<Invite> invites = invitesByTarget.get(target);
        if (invites == null) return;
        invites.remove(invite);
        if (invites.isEmpty()) invitesByTarget.remove(target);
    }
    private void removeInvitesFromLeader(UUID leader, UUID exceptTarget) {
        invitesByTarget.entrySet().removeIf(entry -> {
            if (Objects.equals(entry.getKey(), exceptTarget)) return false;
            entry.getValue().removeIf(invite -> invite.leader.equals(leader));
            return entry.getValue().isEmpty();
        });
    }
    private boolean isBlocked(Player player) { return plugin.inArena(player) || plugin.inDuel(player); }
    private boolean isPartyQueuedOrPlaying(Set<UUID> party) {
        for (UUID id : party) {
            Player member = Bukkit.getPlayer(id);
            if (member != null && (plugin.duels().isQueued(member) || plugin.inDuel(member))) return true;
        }
        return false;
    }
    private void refreshHotbar(Player player) { if (player != null && player.isOnline()) plugin.refreshPartyHotbar(player); }
    private static void checkThread() { if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("PartyManager must only be used on the server thread"); }

    public record InviteInfo(UUID leader, long expiresAt) { }
    private record Invite(UUID leader, long expiresAt) { }
}
