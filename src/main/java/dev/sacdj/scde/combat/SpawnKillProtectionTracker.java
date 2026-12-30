package dev.sacdj.scde.combat;

import dev.sacdj.scde.config.ScdeConfig;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Anti-camping safety net: if the same attacker kills the same victim
 * {@link ScdeConfig#spawnKillProtectionThreshold} times within a rolling
 * window, the victim stops being tag-able BY THAT SPECIFIC ATTACKER for a
 * while - their effects go back to normal so they actually have a fair
 * chance to gear up/escape instead of getting re-tagged (and re-suppressed)
 * the instant they respawn into the same camper. Doesn't touch damage or
 * any other combat mechanic - a camper can still hit and kill them, this
 * only stops the tag itself from re-latching. Off by default; a server
 * without a spawn-camping problem has no reason to have this fire at all.
 */
public final class SpawnKillProtectionTracker {

    private final ScdeConfig config;

    /** victim -> attacker -> recent kill timestamps (ms), pruned to the
     * configured window on every read. */
    private final Map<UUID, Map<UUID, List<Long>>> recentKills = new ConcurrentHashMap<>();
    /** victim -> attacker -> millis until which that attacker specifically
     * can't tag this victim. */
    private final Map<UUID, Map<UUID, Long>> protectedUntilMillis = new ConcurrentHashMap<>();

    public SpawnKillProtectionTracker(ScdeConfig config) {
        this.config = config;
    }

    /** Called on every player death with a known player killer - records
     * the kill and, once the threshold is crossed, grants the victim
     * protection from that specific attacker. */
    public void onKill(Player victim, Player attacker) {
        if (!config.spawnKillProtectionEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        long windowMs = config.spawnKillProtectionWindowSeconds() * 1000;

        List<Long> timestamps = recentKills
                .computeIfAbsent(victim.getUniqueId(), id -> new ConcurrentHashMap<>())
                .computeIfAbsent(attacker.getUniqueId(), id -> new CopyOnWriteArrayList<>());
        timestamps.removeIf(t -> now - t > windowMs);
        timestamps.add(now);

        if (timestamps.size() >= config.spawnKillProtectionThreshold()) {
            timestamps.clear();
            protectedUntilMillis
                    .computeIfAbsent(victim.getUniqueId(), id -> new ConcurrentHashMap<>())
                    .put(attacker.getUniqueId(), now + config.spawnKillProtectionDurationSeconds() * 1000);
        }
    }

    /** @return true if {@code attacker} specifically is currently unable
     * to tag {@code victim} due to repeat kills. */
    public boolean isProtectedFrom(Player victim, Player attacker) {
        Map<UUID, Long> perAttacker = protectedUntilMillis.get(victim.getUniqueId());
        if (perAttacker == null) {
            return false;
        }
        Long until = perAttacker.get(attacker.getUniqueId());
        return until != null && System.currentTimeMillis() < until;
    }
}
