package dev.sacdj.scde.combat;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.effect.EffectManager;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns the tagged/untagged state machine - event-driven, not polled, same
 * pattern as the sibling item-disabling plugin's CombatManager: each
 * tagged player gets exactly one scheduled expiry task (cancelled and
 * rescheduled on retag), not a global tick loop.
 *
 * <p>MVP display is a plain actionbar line + title-on-tag only - no
 * flash-on-tag animation, floating text-display countdown, or below-name
 * scoreboard timer yet (all straightforward follow-ups, see the sibling
 * plugin's own CombatManager for the pattern to port once this core engine
 * is validated live).
 */
public final class CombatManager {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final JavaPlugin plugin;
    private final ScdeConfig config;
    private final EffectManager effectManager;

    private final Map<UUID, CombatState> tagged = new ConcurrentHashMap<>();
    private BukkitTask actionBarTask;
    private BukkitTask passiveRestoreTask;
    private long passiveRestoreTickCounter;

    public CombatManager(JavaPlugin plugin, ScdeConfig config, EffectManager effectManager) {
        this.plugin = plugin;
        this.config = config;
        this.effectManager = effectManager;
    }

    public void start() {
        actionBarTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickActionBars, 0L, 20L);
        // 1-tick resolution so combat.passive-restore-interval-ticks stays
        // live-reloadable without rescheduling anything - tickPassiveRestore
        // itself throttles the real work against that value.
        passiveRestoreTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickPassiveRestore, 0L, 1L);
    }

    public void stop() {
        if (actionBarTask != null) {
            actionBarTask.cancel();
        }
        if (passiveRestoreTask != null) {
            passiveRestoreTask.cancel();
        }
        for (CombatState state : tagged.values()) {
            state.cancel();
        }
        tagged.clear();
        effectManager.stop();
    }

    public boolean isTagged(Player player) {
        return tagged.containsKey(player.getUniqueId());
    }

    public Set<UUID> taggedPlayers() {
        return tagged.keySet();
    }

    public void tag(Player player) {
        UUID id = player.getUniqueId();
        Instant expiresAt = Instant.now().plus(config.combatDuration());

        CombatState existing = tagged.get(id);
        boolean isFreshTag = existing == null;

        BukkitTask expiryTask = scheduleExpiry(player, config.combatDuration());

        if (existing != null) {
            if (config.retagResetsTimer()) {
                existing.reschedule(expiresAt, expiryTask);
            } else {
                // not resetting the timer, so this retag's own expiry task is
                // redundant - the original one is still ticking down correctly.
                expiryTask.cancel();
            }
        } else {
            tagged.put(id, new CombatState(expiresAt, expiryTask));
        }

        effectManager.suppress(player);

        if (isFreshTag) {
            announceTagged(player);
        }
    }

    public void release(Player player) {
        CombatState state = tagged.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        state.cancel();
        effectManager.restore(player);
        announceReleased(player);
    }

    /** State-machine cleanup only, for death - deliberately does NOT
     * restore frozen effects (vanilla already wiped them; {@link
     * dev.sacdj.scde.combat.CombatListener#onDeath} calls {@link
     * EffectManager#discardOnDeath} itself, separately, before this). */
    public void releaseAfterDeath(Player player) {
        CombatState state = tagged.remove(player.getUniqueId());
        if (state != null) {
            state.cancel();
        }
    }

    private BukkitTask scheduleExpiry(Player player, Duration duration) {
        long ticks = Math.max(1, duration.toMillis() / 50);
        return plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                release(player);
            } else {
                tagged.remove(player.getUniqueId());
            }
        }, ticks);
    }

    private void tickActionBars() {
        if (tagged.isEmpty() || !config.showActionBar()) {
            return;
        }
        long totalMs = Math.max(1, config.combatDuration().toMillis());
        for (UUID id : tagged.keySet()) {
            Player player = plugin.getServer().getPlayer(id);
            CombatState state = tagged.get(id);
            if (player == null || state == null) {
                continue;
            }
            long elapsedMs = totalMs - state.millisRemaining();
            sendActionBar(player, buildCombatText(state, elapsedMs, totalMs));
        }
    }

    private String buildCombatText(CombatState state, long elapsedMs, long totalMs) {
        String suffix = config.showDisabledText() ? " - effects disabled (" : " (";
        return "" + phaseColor(elapsedMs, totalMs) + "✦ In Combat" + suffix + state.secondsRemaining() + "s)";
    }

    /** Red -> gold -> yellow fade across the countdown, in even thirds -
     * same pattern the sibling plugin's actionbar uses. */
    private ChatColor phaseColor(long elapsedMs, long totalMs) {
        long pct = elapsedMs * 100 / totalMs;
        if (pct < 33) {
            return ChatColor.RED;
        } else if (pct < 66) {
            return ChatColor.GOLD;
        }
        return ChatColor.YELLOW;
    }

    private void announceTagged(Player player) {
        if (config.showTitleOnTag()) {
            player.showTitle(Title.title(
                    LEGACY.deserialize(ChatColor.RED + "" + ChatColor.BOLD + "In Combat!"),
                    LEGACY.deserialize(ChatColor.GRAY + "Effects disabled for " + config.combatDuration().toSeconds() + "s"),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1000), Duration.ofMillis(250))));
        }
        if (config.combatSound() != null) {
            player.playSound(player.getLocation(), config.combatSound(), config.combatVolume(), config.combatPitch());
        }
    }

    private void announceReleased(Player player) {
        sendActionBar(player, ChatColor.GREEN + "✔ Combat over - effects re-enabled");
        if (config.safeSound() != null) {
            player.playSound(player.getLocation(), config.safeSound(), config.safeVolume(), config.safePitch());
        }
    }

    private void sendActionBar(Player player, String legacyText) {
        player.sendActionBar(LEGACY.deserialize(legacyText));
    }

    /** Safety net (combat.passive-restore, default on): re-verifies anyone
     * NOT currently tagged has nothing left frozen, catching a stray
     * suppressed effect a bug/desync left behind instead of only ever
     * cleaning up exactly once, right when combat ends normally. {@link
     * EffectManager#restore} is already a cheap no-op for a player with
     * nothing frozen. */
    private void tickPassiveRestore() {
        if (!config.passiveRestore()) {
            return;
        }
        passiveRestoreTickCounter++;
        if (passiveRestoreTickCounter % config.passiveRestoreIntervalTicks() != 0) {
            return;
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (!isTagged(player)) {
                effectManager.restore(player);
            }
        }
    }
}
