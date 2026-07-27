package dev.sacdj.scde.combat;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.effect.EffectManager;
import dev.sacdj.scdcc.FamilyStatusApi;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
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
 * <p>Display is a fresh-tag flash + title-on-tag + steady-state actionbar -
 * no floating text-display countdown or below-name scoreboard timer yet
 * (straightforward follow-ups, see the sibling plugin's own CombatManager
 * for the pattern to port once wanted).
 */
public final class CombatManager {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final JavaPlugin plugin;
    private final ScdeConfig config;
    private final EffectManager effectManager;

    private final Map<UUID, CombatState> tagged = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> flashTasks = new ConcurrentHashMap<>();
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
        for (BukkitTask task : flashTasks.values()) {
            task.cancel();
        }
        flashTasks.clear();
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            for (UUID id : tagged.keySet()) {
                Player player = plugin.getServer().getPlayer(id);
                if (player != null) {
                    family.clearStatus(player, "scde");
                }
            }
        }
        for (CombatState state : tagged.values()) {
            state.cancel();
        }
        tagged.clear();
        effectManager.stop();
    }

    private FamilyStatusApi familyStatus() {
        return Bukkit.getServicesManager().load(FamilyStatusApi.class);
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
        } else if (config.showRetagFlash() && config.retagResetsTimer()) {
            // a hit while already tagged that actually resets the timer -
            // actionbar flash only (reuses the same fresh-tag flash
            // mechanism), no title/sound. Nothing to flash about if the
            // timer didn't reset (retag-resets-timer off).
            startTagFlash(player);
        }
    }

    public void release(Player player) {
        CombatState state = tagged.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        state.cancel();
        cancelFlash(player.getUniqueId());
        effectManager.restore(player);
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            family.clearStatus(player, "scde");
        }
        announceReleased(player);
    }

    /** State-machine cleanup for quit specifically - reapplying frozen
     * effects on a player mid-disconnect isn't reliable (see {@link
     * EffectManager#stashForRelog}'s doc), so this stashes them for their
     * next join instead of calling {@link #release}'s normal immediate
     * {@code restore}. No announce* calls either - nothing to show an
     * about-to-disconnect player. */
    public void releaseOnQuit(Player player) {
        CombatState state = tagged.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        state.cancel();
        cancelFlash(player.getUniqueId());
        effectManager.stashForRelog(player);
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            family.clearStatus(player, "scde");
        }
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
        cancelFlash(player.getUniqueId());
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            family.clearStatus(player, "scde");
        }
    }

    private void cancelFlash(UUID id) {
        BukkitTask flashTask = flashTasks.remove(id);
        if (flashTask != null) {
            flashTask.cancel();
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
        FamilyStatusApi family = familyStatus();
        for (UUID id : tagged.keySet()) {
            Player player = plugin.getServer().getPlayer(id);
            CombatState state = tagged.get(id);
            if (player == null || state == null) {
                continue;
            }
            long elapsedMs = totalMs - state.millisRemaining();
            if (family != null) {
                family.setStatus(player, "scde", buildFamilyFragment(state, elapsedMs, totalMs));
            } else {
                sendActionBar(player, buildCombatText(state, elapsedMs, totalMs));
            }
        }
    }

    private String buildCombatText(CombatState state, long elapsedMs, long totalMs) {
        String suffix = config.showDisabledText() ? " - effects disabled (" : " (";
        return "" + config.actionbarIconColor() + "✦ " + phaseColor(elapsedMs, totalMs)
                + "In Combat" + suffix + state.secondsRemaining() + "s)";
    }

    /** Compact icon+seconds fragment for SCDCC's combined actionbar - the
     * icon renders in the product's own configured color, the seconds in
     * the usual red/gold/yellow phase fade. */
    private Component buildFamilyFragment(CombatState state, long elapsedMs, long totalMs) {
        return LEGACY.deserialize("" + config.actionbarIconColor() + "✦ "
                + phaseColor(elapsedMs, totalMs) + state.secondsRemaining() + "s");
    }

    /** Same text as {@link #buildCombatText}, but with a flashing yellow/
     * white "(Tagged!) " prefix for the first second after a fresh tag (or
     * a retag that reset the timer) - dark_red for the countdown itself
     * during that window, not yet phase-graded. Mirrors the sibling
     * plugin's own fresh-tag flash exactly. */
    private String buildTaggedFlashText(CombatState state, boolean flashOn) {
        String suffix = config.showDisabledText() ? " - effects disabled (" : " (";
        ChatColor flashColor = flashOn ? ChatColor.YELLOW : ChatColor.WHITE;
        return "" + flashColor + ChatColor.BOLD + "(Tagged!) " + config.actionbarIconColor()
                + "✦ " + ChatColor.DARK_RED + "In Combat" + suffix + state.secondsRemaining() + "s)";
    }

    /** Compact flash variant of {@link #buildFamilyFragment} for SCDCC's
     * combined actionbar during the fresh-tag/retag flash window. */
    private Component buildFamilyFlashFragment(CombatState state, boolean flashOn) {
        ChatColor flashColor = flashOn ? ChatColor.YELLOW : ChatColor.WHITE;
        return LEGACY.deserialize("" + flashColor + ChatColor.BOLD + "(Tagged!) "
                + config.actionbarIconColor() + "✦ " + ChatColor.DARK_RED + state.secondsRemaining() + "s");
    }

    /** Runs at 100ms resolution (2 ticks) for exactly the first second after
     * a fresh tag (or a timer-resetting retag) then self-cancels;
     * {@link #tickActionBars}'s normal 1/sec cadence takes over seamlessly
     * afterward. Bounded to 10 short-lived packets per call, not a
     * sustained cost. */
    private void startTagFlash(Player player) {
        UUID id = player.getUniqueId();
        cancelFlash(id);
        int[] iteration = {0};
        BukkitTask[] holder = new BukkitTask[1];
        holder[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            CombatState state = tagged.get(id);
            if (state == null || !player.isOnline() || iteration[0] >= 10) {
                holder[0].cancel();
                flashTasks.remove(id);
                return;
            }
            boolean flashOn = iteration[0] % 2 == 0;
            FamilyStatusApi family = familyStatus();
            if (family != null) {
                family.setStatus(player, "scde", buildFamilyFlashFragment(state, flashOn));
            } else {
                sendActionBar(player, buildTaggedFlashText(state, flashOn));
            }
            iteration[0]++;
        }, 0L, 2L);
        flashTasks.put(id, holder[0]);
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
        if (config.showActionBar()) {
            startTagFlash(player);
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
