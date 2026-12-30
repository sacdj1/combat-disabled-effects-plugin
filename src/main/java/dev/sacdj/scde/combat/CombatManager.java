package dev.sacdj.scde.combat;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.effect.EffectManager;
import dev.sacdj.scdcc.FamilyBelowNameApi;
import dev.sacdj.scdcc.FamilySoundApi;
import dev.sacdj.scdcc.FamilyStatusApi;
import dev.sacdj.scdcc.FamilyTimerDisplayApi;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;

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
    private final OneShotTracker oneShotTracker;

    private final Map<UUID, CombatState> tagged = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> flashTasks = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> timerDisplays = new ConcurrentHashMap<>();
    private BukkitTask actionBarTask;
    private BukkitTask timerDisplayTask;
    private BukkitTask passiveRestoreTask;
    private long passiveRestoreTickCounter;
    private Objective belowNameObjective;

    public CombatManager(JavaPlugin plugin, ScdeConfig config, EffectManager effectManager, OneShotTracker oneShotTracker) {
        this.plugin = plugin;
        this.config = config;
        this.effectManager = effectManager;
        this.oneShotTracker = oneShotTracker;
    }

    public void start() {
        actionBarTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickActionBars, 0L, 20L);
        // the floating display needs to visibly track a MOVING player, so
        // it runs faster than the actionbar - matches the sibling plugin's
        // own cadence for the same feature.
        timerDisplayTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickTimerDisplays, 0L, 4L);
        // 1-tick resolution so combat.passive-restore-interval-ticks stays
        // live-reloadable without rescheduling anything - tickPassiveRestore
        // itself throttles the real work against that value.
        passiveRestoreTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickPassiveRestore, 0L, 1L);
    }

    public void stop() {
        if (actionBarTask != null) {
            actionBarTask.cancel();
        }
        if (timerDisplayTask != null) {
            timerDisplayTask.cancel();
        }
        if (passiveRestoreTask != null) {
            passiveRestoreTask.cancel();
        }
        for (BukkitTask task : flashTasks.values()) {
            task.cancel();
        }
        flashTasks.clear();
        for (UUID displayId : timerDisplays.values()) {
            Entity display = plugin.getServer().getEntity(displayId);
            if (display != null) {
                display.remove();
            }
        }
        timerDisplays.clear();
        FamilyStatusApi family = familyStatus();
        FamilyTimerDisplayApi familyTimer = familyTimerDisplay();
        if (family != null || familyTimer != null) {
            for (UUID id : tagged.keySet()) {
                Player player = plugin.getServer().getPlayer(id);
                if (player == null) {
                    continue;
                }
                if (family != null) {
                    family.clearStatus(player, "scde");
                }
                if (familyTimer != null) {
                    familyTimer.clearTimerFragment(player, "scde");
                }
            }
        }
        for (CombatState state : tagged.values()) {
            state.cancel();
        }
        tagged.clear();
        effectManager.stop();
        releaseBelowNameObjective();
    }

    private FamilyStatusApi familyStatus() {
        return Bukkit.getServicesManager().load(FamilyStatusApi.class);
    }

    private FamilyBelowNameApi familyBelowName() {
        return Bukkit.getServicesManager().load(FamilyBelowNameApi.class);
    }

    private FamilyTimerDisplayApi familyTimerDisplay() {
        return Bukkit.getServicesManager().load(FamilyTimerDisplayApi.class);
    }

    private FamilySoundApi familySound() {
        return Bukkit.getServicesManager().load(FamilySoundApi.class);
    }

    /** Whether this instant is actually THIS product's turn to play a
     * sound for {@code category} on this player - always true if SCDCC
     * isn't installed or {@code sounds.combine-sounds} is off (today's
     * independent-per-product behavior). */
    private boolean claimSound(Player player, String category) {
        FamilySoundApi family = familySound();
        return family == null || family.claimSound(player, category);
    }

    public boolean isTagged(Player player) {
        return tagged.containsKey(player.getUniqueId());
    }

    public Set<UUID> taggedPlayers() {
        return tagged.keySet();
    }

    /** @return seconds left on this player's tag, or -1 if they aren't
     * currently tagged. */
    public long secondsRemaining(Player player) {
        CombatState state = tagged.get(player.getUniqueId());
        return state == null ? -1 : state.secondsRemaining();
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
            // actionbar flash (reuses the same fresh-tag flash mechanism),
            // no title. Nothing to flash about if the timer didn't reset
            // (retag-resets-timer off). Always shows its own label here
            // (unlike a fresh tag) - by retag time this product's own
            // status is already registered from ongoing combat, so the
            // "am I first" check wouldn't mean the same thing.
            startTagFlash(player, true);
            if (config.playRetagSound() && !config.retagSound().isBlank() && claimSound(player, "retag")) {
                player.playSound(player.getLocation(), config.retagSound(), config.retagVolume(), config.retagPitch());
            }
        }
    }

    public void release(Player player) {
        CombatState state = tagged.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        state.cancel();
        cancelFlash(player.getUniqueId());
        removeLocalTimerDisplay(player.getUniqueId());
        effectManager.restore(player);
        oneShotTracker.onCombatEnd(player);
        if (belowNameObjective != null) {
            belowNameObjective.getScore(player.getName()).resetScore();
        }
        FamilyBelowNameApi familyBelowName = familyBelowName();
        if (familyBelowName != null) {
            familyBelowName.clearBelowNameFragment(player, "scde");
        }
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            family.clearStatus(player, "scde");
        }
        FamilyTimerDisplayApi familyTimer = familyTimerDisplay();
        if (familyTimer != null) {
            familyTimer.clearTimerFragment(player, "scde");
        }
        // always call - announceReleased contributes this product's own
        // text unconditionally, but only actually plays a sound/shows a
        // fallback message once every installed product has released this
        // player, so two products expiring on the same tick still only
        // produce one "combat over" moment, not two.
        announceReleased(player);
    }

    /** State-machine cleanup for quit specifically. When {@link
     * ScdeConfig#persistTimerThroughRelog} is on (default), this is
     * deliberately a near no-op: the tag and its frozen effects are left
     * exactly as they are, and the already-scheduled expiry task just
     * keeps counting down server-side regardless of connection state -
     * combat logging doesn't actually escape the timer. Relogging before
     * it fires drops the player right back into {@link #tickActionBars}'s
     * normal per-second updates with no extra handling needed; {@link
     * #catchUpIfExpired} covers the case where it fires while they're
     * still gone.
     *
     * <p>When persisting is off, this is the original behavior: reapplying
     * frozen effects on a player mid-disconnect isn't reliable (see {@link
     * EffectManager#stashForRelog}'s doc), so this stashes them for their
     * next join instead of calling {@link #release}'s normal immediate
     * {@code restore}. */
    public void releaseOnQuit(Player player) {
        cancelFlash(player.getUniqueId());
        removeLocalTimerDisplay(player.getUniqueId());
        if (belowNameObjective != null) {
            belowNameObjective.getScore(player.getName()).resetScore();
        }
        FamilyBelowNameApi familyBelowName = familyBelowName();
        if (familyBelowName != null) {
            familyBelowName.clearBelowNameFragment(player, "scde");
        }
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            family.clearStatus(player, "scde");
        }
        FamilyTimerDisplayApi familyTimer = familyTimerDisplay();
        if (familyTimer != null) {
            familyTimer.clearTimerFragment(player, "scde");
        }
        if (config.persistTimerThroughRelog()) {
            return;
        }
        CombatState state = tagged.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        state.cancel();
        effectManager.stashForRelog(player);
    }

    /** Called on join, after {@link EffectManager#reapplyStashed} - covers
     * the case where {@link ScdeConfig#persistTimerThroughRelog} kept a
     * tag alive through a disconnect and the timer actually ran out while
     * the player was still gone: {@link #scheduleExpiry}'s own task can't
     * safely restore effects on an offline player, so it defers instead of
     * releasing. This finishes that release now that it's safe to do so.
     * A no-op if they're still within their timer (nothing to catch up on)
     * or weren't tagged at all. */
    public void catchUpIfExpired(Player player) {
        CombatState state = tagged.get(player.getUniqueId());
        if (state != null && state.millisRemaining() <= 0) {
            release(player);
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
        removeLocalTimerDisplay(player.getUniqueId());
        if (belowNameObjective != null) {
            belowNameObjective.getScore(player.getName()).resetScore();
        }
        FamilyBelowNameApi familyBelowName = familyBelowName();
        if (familyBelowName != null) {
            familyBelowName.clearBelowNameFragment(player, "scde");
        }
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            family.clearStatus(player, "scde");
        }
        FamilyTimerDisplayApi familyTimer = familyTimerDisplay();
        if (familyTimer != null) {
            familyTimer.clearTimerFragment(player, "scde");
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
        updateBelowNameObjective();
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

    /** Floating countdown that follows above a tagged player's head - a
     * real in-world {@link TextDisplay}, not an actionbar/title. Position
     * is re-teleported every pass with a matching interpolation duration,
     * so it reads as smoothly following a moving player rather than
     * snapping. When SCDCC is present, delegates to its combined display
     * (one shared floating text covering every installed product) instead
     * of spawning its own. */
    private void tickTimerDisplays() {
        if (!config.showTimerTextDisplay() || tagged.isEmpty()) {
            return;
        }
        long totalMs = Math.max(1, config.combatDuration().toMillis());
        FamilyTimerDisplayApi family = familyTimerDisplay();
        for (UUID id : tagged.keySet()) {
            Player player = plugin.getServer().getPlayer(id);
            CombatState state = tagged.get(id);
            if (player == null || state == null) {
                continue;
            }
            // a floating TextDisplay is a real in-world entity, entirely
            // independent of the player's own visibility - it would keep
            // rendering right above them regardless of Invisibility,
            // silently giving away the exact location of someone who's
            // supposed to be hidden. Skip it (and clear it from the
            // combined display too) for as long as that's active.
            if (player.hasPotionEffect(org.bukkit.potion.PotionEffectType.INVISIBILITY)) {
                removeLocalTimerDisplay(id);
                if (family != null) {
                    family.clearTimerFragment(player, "scde");
                }
                continue;
            }
            long elapsedMs = totalMs - state.millisRemaining();
            boolean flashPhase = elapsedMs < 1000;
            ChatColor color = flashPhase
                    ? ((elapsedMs / 100) % 2 == 0 ? ChatColor.YELLOW : ChatColor.WHITE)
                    : phaseColor(elapsedMs, totalMs);
            // off by default: the icon keeps its own fixed configured
            // color, only the seconds phase-fade/flash - matches how the
            // actionbar already renders it.
            ChatColor iconColor = config.timerDisplayIconFollowsPhase() ? color : config.actionbarIconColor();
            String text = "" + iconColor + ChatColor.BOLD + config.actionbarIcon() + " " + color + state.secondsRemaining() + "s";
            if (family != null) {
                family.setTimerFragment(player, "scde", LEGACY.deserialize(text));
                removeLocalTimerDisplay(id);
            } else {
                TextDisplay display = timerDisplayFor(id);
                if (display == null) {
                    display = spawnTimerDisplay(player);
                    timerDisplays.put(id, display.getUniqueId());
                }
                display.text(LEGACY.deserialize(text));
                display.teleport(player.getLocation().add(0, 2.6, 0));
            }
        }
    }

    private TextDisplay timerDisplayFor(UUID playerId) {
        UUID displayId = timerDisplays.get(playerId);
        if (displayId == null) {
            return null;
        }
        Entity entity = plugin.getServer().getEntity(displayId);
        return entity instanceof TextDisplay display ? display : null;
    }

    private TextDisplay spawnTimerDisplay(Player player) {
        Location loc = player.getLocation().add(0, 2.6, 0);
        return player.getWorld().spawn(loc, TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setAlignment(TextDisplay.TextAlignment.CENTER);
            td.setSeeThrough(false);
            td.setDefaultBackground(false);
            td.setBackgroundColor(Color.fromARGB(64, 0, 0, 0));
            td.setInterpolationDuration(4);
            td.setInterpolationDelay(0);
            // interpolationDuration above only smooths the Transformation
            // (scale/rotation) - it does nothing for the repeated
            // display.teleport() calls in tickTimerDisplays, which were a
            // hard snap every pass with no smoothing at all until this.
            td.setTeleportDuration((int) config.timerDisplayTeleportDurationTicks());
        });
    }

    private void removeLocalTimerDisplay(UUID id) {
        UUID displayId = timerDisplays.remove(id);
        if (displayId != null) {
            Entity display = plugin.getServer().getEntity(displayId);
            if (display != null) {
                display.remove();
            }
        }
    }

    private String buildCombatText(CombatState state, long elapsedMs, long totalMs) {
        return renderActionbar(config.actionbarFormat(), phaseColor(elapsedMs, totalMs), state.secondsRemaining());
    }

    /** Substitutes {@link ScdeConfig#actionbarFormat}/{@link
     * ScdeConfig#actionbarFamilyFormat}'s placeholders - {icon}, {phase}
     * (a raw color code, not text - applies to whatever follows it),
     * {seconds}, {disabled-text}. Plain string replacement, not a real
     * templating engine - fine for the small fixed placeholder set this
     * supports. */
    private String renderActionbar(String template, ChatColor phaseColor, long seconds) {
        return template
                .replace("{icon}", "" + config.actionbarIconColor() + config.actionbarIcon())
                .replace("{phase}", phaseColor.toString())
                .replace("{disabled-text}", config.showDisabledText() ? " - effects disabled" : "")
                .replace("{seconds}", String.valueOf(seconds));
    }

    /** Compact icon+seconds fragment for SCDCC's combined actionbar - the
     * icon renders in the product's own configured color, the seconds in
     * the usual red/gold/yellow phase fade. */
    private Component buildFamilyFragment(CombatState state, long elapsedMs, long totalMs) {
        return LEGACY.deserialize(renderActionbar(config.actionbarFamilyFormat(), phaseColor(elapsedMs, totalMs), state.secondsRemaining()));
    }

    /** Same text as {@link #buildCombatText}, but with a flashing yellow/
     * white "(Tagged!) " prefix for the first second after a fresh tag (or
     * a retag that reset the timer) - dark_red for the countdown itself
     * during that window, not yet phase-graded. Mirrors the sibling
     * plugin's own fresh-tag flash exactly. */
    private String buildTaggedFlashText(CombatState state, boolean flashOn) {
        String suffix = config.showDisabledText() ? " - effects disabled (" : " (";
        ChatColor flashColor = flashOn ? ChatColor.YELLOW : ChatColor.WHITE;
        return "" + flashColor + ChatColor.BOLD + tagFlashLabel() + config.actionbarIconColor()
                + config.actionbarIcon() + " " + ChatColor.DARK_RED + "In Combat" + suffix + state.secondsRemaining() + "s)";
    }

    /** "(Tagged!) " by default, or {@link ScdeConfig#tagFlashSymbol} + a
     * space when {@link ScdeConfig#tagFlashUseSymbol} is on - much more
     * compact in a combined actionbar where two or three products' own
     * flash prefixes could otherwise all show at once. */
    private String tagFlashLabel() {
        return config.tagFlashUseSymbol() ? config.tagFlashSymbol() + " " : "(Tagged!) ";
    }

    /** Compact flash variant of {@link #buildFamilyFragment} for SCDCC's
     * combined actionbar during the fresh-tag/retag flash window.
     * {@code showLabel} is false when a sibling product already claimed
     * the "(Tagged!)"/symbol label for this same fresh tag, so it isn't
     * repeated for every product. */
    private Component buildFamilyFlashFragment(CombatState state, boolean flashOn, boolean showLabel) {
        ChatColor flashColor = flashOn ? ChatColor.YELLOW : ChatColor.WHITE;
        String label = showLabel ? tagFlashLabel() : "";
        return LEGACY.deserialize("" + flashColor + ChatColor.BOLD + label
                + config.actionbarIconColor() + config.actionbarIcon() + " " + ChatColor.DARK_RED + state.secondsRemaining() + "s");
    }

    /** Runs at 100ms resolution (2 ticks) for exactly the first second after
     * a fresh tag (or a timer-resetting retag) then self-cancels;
     * {@link #tickActionBars}'s normal 1/sec cadence takes over seamlessly
     * afterward. Bounded to 10 short-lived packets per call, not a
     * sustained cost. */
    private static final long TAG_FLASH_TOTAL_TICKS = 30L;

    private void startTagFlash(Player player, boolean showFlashLabel) {
        UUID id = player.getUniqueId();
        cancelFlash(id);
        long intervalTicks = config.tagFlashIntervalTicks();
        int maxIterations = (int) Math.max(1, TAG_FLASH_TOTAL_TICKS / intervalTicks);
        int[] iteration = {0};
        BukkitTask[] holder = new BukkitTask[1];
        holder[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            CombatState state = tagged.get(id);
            if (state == null || !player.isOnline() || iteration[0] >= maxIterations) {
                holder[0].cancel();
                flashTasks.remove(id);
                return;
            }
            boolean flashOn = iteration[0] % 2 == 0;
            FamilyStatusApi family = familyStatus();
            if (family != null) {
                family.setStatus(player, "scde", buildFamilyFlashFragment(state, flashOn, showFlashLabel));
            } else {
                sendActionBar(player, buildTaggedFlashText(state, flashOn));
            }
            iteration[0]++;
        }, 0L, intervalTicks);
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
        FamilyStatusApi family = familyStatus();
        // captured BEFORE any of this product's own status is registered
        // below, so it reflects whether a SIBLING product already claimed
        // this fresh tag's flash label, not this product's own entry.
        boolean showFlashLabel = family == null || family.claimTagFlashLabel(player);
        if (config.showTitleOnTag()) {
            player.showTitle(Title.title(
                    LEGACY.deserialize(ChatColor.RED + "" + ChatColor.BOLD + "In Combat!"),
                    LEGACY.deserialize(ChatColor.GRAY + "Effects disabled for " + config.combatDuration().toSeconds() + "s"),
                    Title.Times.times(Duration.ofMillis(config.titleFadeInMs()),
                            Duration.ofMillis(config.titleStayMs()), Duration.ofMillis(config.titleFadeOutMs()))));
        }
        if (!config.combatSound().isBlank() && claimSound(player, "combat-tag")) {
            player.playSound(player.getLocation(), config.combatSound(), config.combatVolume(), config.combatPitch());
        }
        if (config.showActionBar()) {
            startTagFlash(player, showFlashLabel);
        }
    }

    /** Called on EVERY release, unconditionally - not just when this
     * product happens to be the last one still holding the player's tag.
     * Text always goes through {@link FamilyStatusApi#announceRelease}
     * when SCDCC is present, which only actually shows the combined line
     * once every installed product has contributed; sound (and the
     * standalone fallback text) stays gated on {@link
     * FamilyStatusApi#hasAnyStatus} exactly as before, so it still only
     * fires once, from whichever product is truly last. */
    private void announceReleased(Player player) {
        FamilyStatusApi family = familyStatus();
        if (family != null) {
            family.announceRelease(player, "scde", Component.text("effects re-enabled").color(NamedTextColor.GREEN));
        }
        if (family != null && family.hasAnyStatus(player)) {
            return;
        }
        if (family == null) {
            sendActionBar(player, ChatColor.GREEN + "✔ Combat over - effects re-enabled");
        }
        if (!config.safeSound().isBlank() && claimSound(player, "safe")) {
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

    /** below_name is a single GLOBAL scoreboard slot shared by the whole
     * server, same caveat the datapack's own show_timer_above_head has -
     * this only claims it while the setting is on and hands it back
     * (clears instead of restoring some other prior use, unlike the
     * datapack's belowname-restore-objective - this plugin doesn't yet
     * track what, if anything, was using the slot before it) the instant
     * it's turned off. */
    private void updateBelowNameObjective() {
        if (!config.showTimerAboveHead()) {
            releaseBelowNameObjective();
            FamilyBelowNameApi family = familyBelowName();
            if (family != null) {
                for (UUID id : tagged.keySet()) {
                    Player player = plugin.getServer().getPlayer(id);
                    if (player != null) {
                        family.clearBelowNameFragment(player, "scde");
                    }
                }
            }
            return;
        }
        FamilyBelowNameApi family = familyBelowName();
        if (family != null) {
            // SCDCC owns the single global below_name objective when
            // installed - this product only ever contributes its own
            // fragment to it, never touches the slot directly.
            releaseBelowNameObjective();
            for (UUID id : tagged.keySet()) {
                Player player = plugin.getServer().getPlayer(id);
                CombatState state = tagged.get(id);
                if (player == null || state == null) {
                    continue;
                }
                String text = "" + config.actionbarIconColor() + config.actionbarIcon() + " " + state.secondsRemaining() + "s";
                family.setBelowNameFragment(player, "scde", LEGACY.deserialize(text));
            }
            return;
        }
        if (belowNameObjective == null) {
            var scoreboard = plugin.getServer().getScoreboardManager().getMainScoreboard();
            Objective existing = scoreboard.getObjective("scde_sec");
            belowNameObjective = existing != null ? existing
                    : scoreboard.registerNewObjective("scde_sec", "dummy",
                            LEGACY.deserialize(config.actionbarIconColor() + "" + config.actionbarIcon()));
            belowNameObjective.setDisplaySlot(DisplaySlot.BELOW_NAME);
        }
        belowNameObjective.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.styled(
                net.kyori.adventure.text.format.Style.style(iconTextColor())));
        for (UUID id : tagged.keySet()) {
            Player player = plugin.getServer().getPlayer(id);
            CombatState state = tagged.get(id);
            if (player == null || state == null) {
                continue;
            }
            belowNameObjective.getScore(player.getName()).setScore((int) state.secondsRemaining());
        }
    }

    /** {@link ScdeConfig#actionbarIconColor} converted from the legacy
     * bungee ChatColor this plugin otherwise uses everywhere, to the
     * Adventure NamedTextColor the numberFormat API needs. */
    private net.kyori.adventure.text.format.NamedTextColor iconTextColor() {
        net.kyori.adventure.text.format.NamedTextColor color = net.kyori.adventure.text.format.NamedTextColor.NAMES.value(
                config.actionbarIconColor().name().toLowerCase(java.util.Locale.ROOT));
        return color != null ? color : net.kyori.adventure.text.format.NamedTextColor.WHITE;
    }

    private void releaseBelowNameObjective() {
        if (belowNameObjective == null) {
            return;
        }
        belowNameObjective.unregister();
        belowNameObjective = null;
    }
}
