package dev.sacdj.scde.effect;

import dev.sacdj.scde.config.ScdeConfig;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Freezes and later restores disabled-list potion effects across a
 * player's combat tag - the effect equivalent of the sibling item-disabling
 * plugin's DisguiseManager, but structurally simpler: a potion effect has
 * no "picked it up sideways" pathway the way an item does (drop, chest,
 * item frame, ...) - the only way to GAIN one is through the single
 * cancellable {@link org.bukkit.event.entity.EntityPotionEffectEvent}, so
 * there's nothing to reconcile/track-through-inventories here. Holding the
 * actual {@link PotionEffect} object captured at strip time and reapplying
 * it completely unchanged later means the frozen duration/amplifier/flags
 * are never recalculated or degraded - same "paused reality" idea as the
 * sibling plugin restoring the exact original ItemStack, not a rebuilt one.
 */
public final class EffectManager {

    private final JavaPlugin plugin;
    private final ScdeConfig config;

    private final Map<UUID, Map<PotionEffectType, PotionEffect>> frozen = new ConcurrentHashMap<>();
    private final Map<UUID, List<BukkitTask>> overrideTasks = new ConcurrentHashMap<>();

    public EffectManager(JavaPlugin plugin, ScdeConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    public void stop() {
        for (List<BukkitTask> tasks : overrideTasks.values()) {
            for (BukkitTask task : tasks) {
                task.cancel();
            }
        }
        overrideTasks.clear();
        frozen.clear();
    }

    /** Called once, on a player's FIRST tag only - a retag mid-fight is a
     * no-op here (nothing new to strip; {@link EffectGainListener} alone
     * already blocks anything gained since). Snapshots and strips any
     * already-active disabled-list effects; {@link
     * Player#getActivePotionEffects()} already returns REMAINING duration,
     * so the snapshot IS the frozen value with no manual time math. */
    public void suppress(Player player) {
        UUID id = player.getUniqueId();
        if (frozen.containsKey(id)) {
            return;
        }
        Map<PotionEffectType, PotionEffect> captured = new HashMap<>();
        for (PotionEffect active : new ArrayList<>(player.getActivePotionEffects())) {
            if (config.disabledEffectTypes().contains(active.getType())) {
                captured.put(active.getType(), active);
            }
        }
        if (captured.isEmpty()) {
            return;
        }
        for (PotionEffectType type : captured.keySet()) {
            player.removePotionEffect(type);
        }
        frozen.put(id, captured);
        scheduleOverrides(player, captured.keySet());
    }

    /** disabled-effects.duration-overrides lets a specific effect type
     * restore earlier (or later) than the rest of the player's combat tag,
     * on its own timer starting from the moment IT got suppressed - mirrors
     * the sibling plugin's per-item *-duration-ms overrides. */
    private void scheduleOverrides(Player player, Iterable<PotionEffectType> types) {
        List<BukkitTask> tasks = new ArrayList<>();
        for (PotionEffectType type : types) {
            long overrideMs = config.effectDurationOverrideMs(type);
            if (overrideMs <= 0) {
                continue;
            }
            long ticks = Math.max(1, overrideMs / 50);
            tasks.add(plugin.getServer().getScheduler().runTaskLater(plugin,
                    () -> restoreSingleEffect(player, type), ticks));
        }
        if (!tasks.isEmpty()) {
            overrideTasks.put(player.getUniqueId(), tasks);
        }
    }

    private void restoreSingleEffect(Player player, PotionEffectType type) {
        Map<PotionEffectType, PotionEffect> captured = frozen.get(player.getUniqueId());
        if (captured == null) {
            // already gone - full restore()/discardOnDeath() beat this timer to it.
            return;
        }
        PotionEffect effect = captured.remove(type);
        if (effect == null) {
            return;
        }
        if (captured.isEmpty()) {
            frozen.remove(player.getUniqueId());
        }
        player.addPotionEffect(effect);
    }

    /** Reapplies every frozen effect completely unchanged. Called on normal
     * combat release (expiry, proximity drop, quit) - NEVER on death, see
     * {@link #discardOnDeath}. Safe to call on a player with nothing
     * frozen (the passive-restore safety net calls this unconditionally
     * for every untagged online player). */
    public void restore(Player player) {
        UUID id = player.getUniqueId();
        cancelOverrideTasks(id);
        Map<PotionEffectType, PotionEffect> captured = frozen.remove(id);
        if (captured == null || captured.isEmpty()) {
            return;
        }
        for (PotionEffect effect : captured.values()) {
            player.addPotionEffect(effect);
        }
    }

    /** Vanilla wipes ALL active effects on death unconditionally, so a
     * frozen effect must never be reapplied after one - doing so would
     * resurrect a pre-death buff onto the respawned player (a free buff,
     * not just a display glitch) if combat.reset-on-death is off and the
     * tag survives to expire naturally post-respawn. Discards instead of
     * restoring. */
    public void discardOnDeath(Player player) {
        UUID id = player.getUniqueId();
        cancelOverrideTasks(id);
        frozen.remove(id);
    }

    private void cancelOverrideTasks(UUID id) {
        List<BukkitTask> tasks = overrideTasks.remove(id);
        if (tasks != null) {
            for (BukkitTask task : tasks) {
                task.cancel();
            }
        }
    }
}
