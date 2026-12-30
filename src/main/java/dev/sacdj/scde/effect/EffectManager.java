package dev.sacdj.scde.effect;

import dev.sacdj.scde.config.ScdeConfig;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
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
 *
 * <p>{@link #restore} (immediate reapply via {@code addPotionEffect}) is
 * only used while the player is normally online. On quit, {@link
 * #stashForRelog} is used instead - a live mutation on a player mid-
 * disconnect isn't something to keep trusting blind to land in what
 * actually gets saved to disk (confirmed failing in practice: a frozen
 * effect reapplied during {@code PlayerQuitEvent} didn't survive a relog).
 * The frozen data goes into the player's own {@link
 * org.bukkit.persistence.PersistentDataContainer} instead, reliably saved
 * as core NBT regardless of disconnect timing, and gets reapplied on their
 * next {@link #reapplyStashed join}, when they're fully online and normal.
 */
public final class EffectManager {

    private static final String ENTRY_DELIMITER = ";";
    private static final String FIELD_DELIMITER = ":";

    private final JavaPlugin plugin;
    private final ScdeConfig config;
    private final NamespacedKey pendingEffectsKey;

    private final Map<UUID, Map<PotionEffectType, PotionEffect>> frozen = new ConcurrentHashMap<>();
    private final Map<UUID, List<BukkitTask>> overrideTasks = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> ambientDisplayTasks = new ConcurrentHashMap<>();

    public EffectManager(JavaPlugin plugin, ScdeConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.pendingEffectsKey = new NamespacedKey(plugin, "pending_effects");
    }

    public void stop() {
        for (List<BukkitTask> tasks : overrideTasks.values()) {
            for (BukkitTask task : tasks) {
                task.cancel();
            }
        }
        overrideTasks.clear();
        for (BukkitTask task : ambientDisplayTasks.values()) {
            task.cancel();
        }
        ambientDisplayTasks.clear();
        frozen.clear();
    }

    /** Called once, on a player's FIRST tag only - a retag mid-fight is a
     * no-op here (nothing new to strip from what's already active; {@link
     * EffectGainListener} handles anything gained AFTER the tag via {@link
     * #freezeIncoming} instead). Snapshots and strips any already-active
     * disabled-list effects; {@link Player#getActivePotionEffects()}
     * already returns REMAINING duration, so the snapshot IS the frozen
     * value with no manual time math. */
    public void suppress(Player player) {
        UUID id = player.getUniqueId();
        if (frozen.containsKey(id)) {
            return;
        }
        Map<PotionEffectType, PotionEffect> captured = new HashMap<>();
        for (PotionEffect active : new ArrayList<>(player.getActivePotionEffects())) {
            if (config.disabledEffectTypes().contains(active.getType())
                    && active.getAmplifier() >= config.effectMinAmplifier(active.getType())) {
                captured.put(active.getType(), active);
            }
        }
        if (captured.isEmpty()) {
            return;
        }
        int index = 0;
        for (PotionEffectType type : captured.keySet()) {
            player.removePotionEffect(type);
            spawnCancelBurst(player, type, index++);
        }
        frozen.put(id, captured);
        scheduleOverrides(player, captured.keySet());
        startAmbientDisplays(player);
    }

    /** Called by {@link EffectGainListener} instead of just cancelling a
     * disabled-list effect a tagged player is about to gain (a splash
     * potion thrown at them mid-fight, for example) - cancelling outright
     * silently nullified it: the player never got it at all, not even
     * after combat ended. This captures the incoming {@link PotionEffect}
     * (full duration/amplifier/flags, exactly as it would have applied)
     * into the same frozen map {@link #suppress} uses, then cancels the
     * event - so it applies for real once {@link #restore} runs, same as
     * an effect they already had before getting tagged. */
    public void freezeIncoming(Player player, PotionEffect incoming) {
        UUID id = player.getUniqueId();
        Map<PotionEffectType, PotionEffect> captured = frozen.computeIfAbsent(id, k -> new HashMap<>());
        boolean wasEmpty = captured.isEmpty();
        captured.put(incoming.getType(), incoming);
        spawnCancelBurst(player, incoming.getType(), captured.size() - 1);
        scheduleOverrides(player, List.of(incoming.getType()));
        if (wasEmpty) {
            startAmbientDisplays(player);
        }
    }

    private static final Component CANCEL_DISPLAY_GLYPH = Component.text("✦");
    private static final Color CANCEL_DISPLAY_DEFAULT_COLOR = Color.fromRGB(0xF8, 0x18, 0xB8);
    private static final float CANCEL_DISPLAY_RISE_HEIGHT = 0.7f;
    private static final double SPREAD_GOLDEN_ANGLE_DEG = 137.5;
    private static final int SWIRL_POINTS = 3;
    private static final float SWIRL_RISE_HEIGHT = 0.15f;
    private static final double RADIUS_JITTER = 0.2;
    private static final long FOLLOW_UPDATE_INTERVAL_TICKS = 4L;
    private static final int FOLLOW_TELEPORT_DURATION_TICKS = 3;
    private static final Random RANDOM = new Random();

    /** Keeps the cancel-display glyph repeating for as long as a player
     * actually has something frozen - a real potion effect's particles are
     * continuous for its whole active duration, not a single burst, so this
     * re-spawns one glyph per still-frozen effect type every second until
     * {@link #stopAmbientDisplays} cancels it (on restore, stash, death, or
     * plugin stop). One recurring task per tagged player, not a global tick
     * loop, same "scoped to who actually needs it" shape as CombatManager's
     * own actionbar task. */
    private void startAmbientDisplays(Player player) {
        UUID id = player.getUniqueId();
        BukkitTask existing = ambientDisplayTasks.remove(id);
        if (existing != null) {
            existing.cancel();
        }
        long intervalTicks = config.effectParticleIntervalTicks();
        BukkitTask task = plugin.getServer().getScheduler().runTaskTimer(plugin,
                () -> tickAmbientDisplays(player), intervalTicks, intervalTicks);
        ambientDisplayTasks.put(id, task);
    }

    private void tickAmbientDisplays(Player player) {
        UUID id = player.getUniqueId();
        Map<PotionEffectType, PotionEffect> captured = frozen.get(id);
        if (captured == null || captured.isEmpty() || !player.isOnline()) {
            stopAmbientDisplays(id);
            return;
        }
        int index = 0;
        for (PotionEffectType type : captured.keySet()) {
            spawnCancelBurst(player, type, index++);
        }
    }

    private void stopAmbientDisplays(UUID id) {
        BukkitTask task = ambientDisplayTasks.remove(id);
        if (task != null) {
            task.cancel();
        }
    }

    /** One burst of the cosmetic flourish for a single (still) frozen
     * effect, in the effect's own real potion color (same lookup as the
     * Disabled Effects menu's icon coloring, pink fallback for anything
     * without one). Two styles (display.effect-particle-swirl-style):
     * off - one glyph just above the head; on - a handful of smaller
     * glyphs scattered around the whole body, closer to how a real potion
     * effect's ambient particle cloud looks. When display.effect-particle-
     * spread is on, simultaneous effect types get their own angular sector
     * (golden-angle increment) instead of all landing on the same spot.
     * Called once immediately on strip, then repeated by {@link
     * #startAmbientDisplays} for as long as the effect stays frozen. */
    private void spawnCancelBurst(Player player, PotionEffectType type, int effectIndex) {
        // a floating TextDisplay is a real in-world entity, entirely
        // independent of the player's own visibility - it would keep
        // rendering right where they are regardless of Invisibility,
        // silently giving away their exact location even if Invisibility
        // itself isn't the effect being cancelled here.
        if (player.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            return;
        }
        Color color = type.getColor();
        TextColor textColor = TextColor.color((color != null ? color : CANCEL_DISPLAY_DEFAULT_COLOR).asRGB());
        double sectorDeg = config.effectParticleSpread() ? effectIndex * SPREAD_GOLDEN_ANGLE_DEG : 0;
        double baseRadius = config.effectParticleRadius();
        float scale = (float) config.effectParticleScale();
        int lifetimeTicks = config.effectParticleLifetimeTicks();

        if (config.effectParticleSwirlStyle()) {
            for (int i = 0; i < SWIRL_POINTS; i++) {
                double angle = Math.toRadians(sectorDeg + RANDOM.nextDouble() * 360);
                double radius = baseRadius + RANDOM.nextDouble() * RADIUS_JITTER;
                double height = 0.2 + RANDOM.nextDouble() * 1.5;
                spawnGlyph(player, Math.cos(angle) * radius, height, Math.sin(angle) * radius,
                        textColor, scale, lifetimeTicks, SWIRL_RISE_HEIGHT);
            }
        } else {
            double angle = Math.toRadians(sectorDeg);
            double radius = config.effectParticleSpread() && effectIndex > 0 ? baseRadius : 0.0;
            double offsetY = player.getEyeHeight() + 0.3;
            spawnGlyph(player, Math.cos(angle) * radius, offsetY, Math.sin(angle) * radius,
                    textColor, scale, lifetimeTicks, CANCEL_DISPLAY_RISE_HEIGHT);
        }
    }

    /** Spawns one glyph at {@code player}'s current position plus a fixed
     * relative offset (real world position, per point - not folded into
     * the transformation, so multiple simultaneous points/effects each get
     * their own actual spot instead of overlapping) and animates it with
     * two independent, deliberately separate mechanisms: {@link
     * Transformation}'s translation for the local rise (pure client-side
     * interpolation, one packet, no per-tick cost) layered on top of
     * either a static spawn point or, when display.effect-particle-follow-
     * player is on (default), a handful of bounded {@code teleport} calls
     * that re-anchor it to the player's current position as they move -
     * {@link Display#setTeleportDuration} makes each of those glide over
     * {@link #FOLLOW_TELEPORT_DURATION_TICKS} ticks instead of snapping. */
    private void spawnGlyph(Player player, double offsetX, double offsetY, double offsetZ,
                             TextColor color, float scale, int riseTicks, float riseHeight) {
        Location loc = player.getLocation().add(offsetX, offsetY, offsetZ);
        TextDisplay display = loc.getWorld().spawn(loc, TextDisplay.class, entity -> {
            entity.text(CANCEL_DISPLAY_GLYPH.color(color));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setShadowed(false);
            entity.setSeeThrough(false);
            entity.setDefaultBackground(false);
            entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            entity.setPersistent(false);
            entity.setInterpolationDelay(0);
            entity.setInterpolationDuration(riseTicks);
            entity.setTeleportDuration(FOLLOW_TELEPORT_DURATION_TICKS);
        });
        display.setTransformation(new Transformation(
                new Vector3f(0f, riseHeight, 0f),
                new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf()));

        if (config.hideOwnEffectParticles()) {
            player.hideEntity(plugin, display);
        }

        plugin.getServer().getScheduler().runTaskLater(plugin,
                () -> fadeCancelDisplay(display, (byte) 170), Math.max(1, riseTicks / 3));
        plugin.getServer().getScheduler().runTaskLater(plugin,
                () -> fadeCancelDisplay(display, (byte) 80), Math.max(1, riseTicks * 2 / 3));
        plugin.getServer().getScheduler().runTaskLater(plugin,
                display::remove, riseTicks);

        if (config.effectParticleFollowPlayer()) {
            followGlyph(display, player, offsetX, offsetY, offsetZ, riseTicks);
        }
    }

    /** Bounded re-teleport loop (matches {@link #riseTicksToIterations}
     * many updates, then self-cancels - same "bounded, not sustained" shape
     * as CombatManager's own retag flash) that keeps a short-lived glyph
     * anchored to its original relative offset as the player moves,
     * instead of it staying put where it spawned. */
    private void followGlyph(TextDisplay display, Player player, double offsetX, double offsetY,
                              double offsetZ, int riseTicks) {
        int maxIterations = riseTicksToIterations(riseTicks);
        int[] iteration = {0};
        BukkitTask[] holder = new BukkitTask[1];
        holder[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!display.isValid() || !player.isOnline() || iteration[0] >= maxIterations) {
                holder[0].cancel();
                return;
            }
            display.teleport(player.getLocation().add(offsetX, offsetY, offsetZ));
            iteration[0]++;
        }, FOLLOW_UPDATE_INTERVAL_TICKS, FOLLOW_UPDATE_INTERVAL_TICKS);
    }

    private int riseTicksToIterations(int riseTicks) {
        return (int) Math.ceil((double) riseTicks / FOLLOW_UPDATE_INTERVAL_TICKS);
    }

    private void fadeCancelDisplay(TextDisplay display, byte opacity) {
        if (display.isValid()) {
            display.setTextOpacity(opacity);
        }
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
            // append, not overwrite - freezeIncoming can call this again for
            // a single newly-gained type on a player who already has other
            // frozen effects with their own override tasks in flight;
            // replacing the list here would silently orphan those (still
            // running, but no longer reachable from cancelOverrideTasks).
            overrideTasks.computeIfAbsent(player.getUniqueId(), k -> new ArrayList<>()).addAll(tasks);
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
        stopAmbientDisplays(id);
        Map<PotionEffectType, PotionEffect> captured = frozen.remove(id);
        if (captured == null || captured.isEmpty()) {
            return;
        }
        for (PotionEffect effect : captured.values()) {
            player.addPotionEffect(effect);
        }
    }

    /** Called on quit INSTEAD OF {@link #restore} - a player mid-disconnect
     * is not somewhere to trust a live {@code addPotionEffect} call landing
     * in what actually gets saved to disk (see the class-level rationale on
     * why this exists as a separate path). Serializes the frozen effects
     * into the player's own {@link org.bukkit.persistence.PersistentDataContainer}
     * instead - PDC writes are core NBT, saved as part of the same
     * mechanism that persists the rest of the player's data regardless of
     * any disconnect-timing question - and reapplies them on their next
     * {@link #reapplyStashed join} instead, when they're fully online and
     * normal again. */
    public void stashForRelog(Player player) {
        UUID id = player.getUniqueId();
        cancelOverrideTasks(id);
        stopAmbientDisplays(id);
        Map<PotionEffectType, PotionEffect> captured = frozen.remove(id);
        if (captured == null || captured.isEmpty()) {
            return;
        }
        StringBuilder serialized = new StringBuilder();
        boolean first = true;
        for (PotionEffect effect : captured.values()) {
            if (!first) {
                serialized.append(ENTRY_DELIMITER);
            }
            first = false;
            serialized.append(effect.getType().getKey().getKey()).append(FIELD_DELIMITER)
                    .append(effect.getDuration()).append(FIELD_DELIMITER)
                    .append(effect.getAmplifier()).append(FIELD_DELIMITER)
                    .append(effect.isAmbient() ? 1 : 0).append(FIELD_DELIMITER)
                    .append(effect.hasParticles() ? 1 : 0).append(FIELD_DELIMITER)
                    .append(effect.hasIcon() ? 1 : 0);
        }
        player.getPersistentDataContainer().set(pendingEffectsKey, PersistentDataType.STRING, serialized.toString());
    }

    /** Called on join - reverses {@link #stashForRelog}. A no-op if the
     * player has no pending entry (the overwhelmingly common case: this
     * only ever writes something for a player who quit while tagged). */
    public void reapplyStashed(Player player) {
        String serialized = player.getPersistentDataContainer().get(pendingEffectsKey, PersistentDataType.STRING);
        if (serialized == null) {
            return;
        }
        player.getPersistentDataContainer().remove(pendingEffectsKey);
        for (String entry : serialized.split(ENTRY_DELIMITER)) {
            PotionEffect effect = parseEffect(entry);
            if (effect != null) {
                player.addPotionEffect(effect);
            }
        }
    }

    private PotionEffect parseEffect(String entry) {
        String[] fields = entry.split(FIELD_DELIMITER);
        if (fields.length != 6) {
            return null;
        }
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(fields[0]));
        if (type == null) {
            return null;
        }
        try {
            int duration = Integer.parseInt(fields[1]);
            int amplifier = Integer.parseInt(fields[2]);
            boolean ambient = "1".equals(fields[3]);
            boolean particles = "1".equals(fields[4]);
            boolean icon = "1".equals(fields[5]);
            return new PotionEffect(type, duration, amplifier, ambient, particles, icon);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Vanilla wipes ALL active effects on death unconditionally, so by
     * default a frozen effect gets discarded right along with it rather
     * than resurrected onto the respawned player later (a free buff, not
     * just a display glitch, if combat.reset-on-death is off and the tag
     * survives to expire naturally post-respawn). {@code
     * combat.keep-effect-on-death} (off by default) is the explicit opt-in
     * to skip this entirely - the frozen snapshot (and its override tasks/
     * ambient displays) survive death untouched, restored normally
     * whenever combat actually ends. */
    public void discardOnDeath(Player player) {
        if (config.keepEffectOnDeath()) {
            return;
        }
        UUID id = player.getUniqueId();
        cancelOverrideTasks(id);
        stopAmbientDisplays(id);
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
