package dev.sacdj.scde.team;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scdcc.FamilyTeamApi;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory team assignment (not persisted across restarts, same as the
 * sibling item-disabling plugin's TeamManager) - used purely for combat/
 * proximity tag exemptions between teammates. No tab-list coloring in this
 * pass (see the sibling plugin's TeamManager for that pattern to port
 * later, once the core engine is validated).
 *
 * <p>Every public method first checks for SCDCC's {@link FamilyTeamApi}
 * (lazy ServicesManager lookup, never cached) and forwards to it when
 * present, so teaming up via /scde also counts for /scdi and vice versa.
 * Falls back to this class's own local roster when SCDCC isn't installed -
 * identical behavior to before this integration existed.
 */
public final class TeamManager {

    private final JavaPlugin plugin;
    private final ScdeConfig config;

    private final Map<UUID, Integer> teamOf = new ConcurrentHashMap<>();
    private final Map<UUID, PendingRequest> pendingRequests = new ConcurrentHashMap<>();
    private final AtomicInteger nextTeamId = new AtomicInteger(1);
    private BukkitTask expiryTask;

    public TeamManager(JavaPlugin plugin, ScdeConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    public void start() {
        expiryTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::expireStale, 20L, 20L);
    }

    public void stop() {
        if (expiryTask != null) {
            expiryTask.cancel();
        }
    }

    private FamilyTeamApi family() {
        return Bukkit.getServicesManager().load(FamilyTeamApi.class);
    }

    public int teamOf(Player player) {
        FamilyTeamApi family = family();
        if (family != null) {
            return family.teamOf(player);
        }
        return teamOf.getOrDefault(player.getUniqueId(), 0);
    }

    public boolean sameTeam(Player a, Player b) {
        FamilyTeamApi family = family();
        if (family != null) {
            return family.sameTeam(a, b);
        }
        int teamA = teamOf(a);
        int teamB = teamOf(b);
        return teamA != 0 && teamA == teamB;
    }

    public void reset(Player player) {
        FamilyTeamApi family = family();
        if (family != null) {
            family.reset(player);
            return;
        }
        teamOf.remove(player.getUniqueId());
    }

    /** @return an error message, or null on success (a request was sent). */
    public String request(Player requester, Player target) {
        FamilyTeamApi family = family();
        if (family != null) {
            return family.request(requester, target);
        }
        if (requester.getUniqueId().equals(target.getUniqueId())) {
            return "You can't team up with yourself.";
        }
        pendingRequests.put(target.getUniqueId(), new PendingRequest(requester.getUniqueId(), System.currentTimeMillis()));
        return null;
    }

    /** @return an error message, or null on success (target joined the requester's team). */
    public String confirm(Player target) {
        FamilyTeamApi family = family();
        if (family != null) {
            return family.confirm(target);
        }
        PendingRequest request = pendingRequests.remove(target.getUniqueId());
        if (request == null) {
            return "You don't have a pending team request.";
        }
        Player requester = Bukkit.getPlayer(request.requesterId());
        if (requester == null || !requester.isOnline()) {
            return "That player isn't online anymore.";
        }
        int requesterTeam = teamOf(requester);
        if (requesterTeam == 0) {
            requesterTeam = nextTeamId.getAndIncrement();
            teamOf.put(requester.getUniqueId(), requesterTeam);
        }
        teamOf.put(target.getUniqueId(), requesterTeam);
        return null;
    }

    private void expireStale() {
        long timeoutMs = config.teamRequestTimeoutSeconds() * 1000;
        long now = System.currentTimeMillis();
        pendingRequests.entrySet().removeIf(entry -> now - entry.getValue().sentAtMillis() > timeoutMs);
    }

    private record PendingRequest(UUID requesterId, long sentAtMillis) {
    }
}
