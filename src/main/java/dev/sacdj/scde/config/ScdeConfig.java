package dev.sacdj.scde.config;

import dev.sacdj.scdcc.FamilyOverrideApi;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Thin typed wrapper over config.yml, same pattern as the sibling Combat
 * Disabled Items plugin's {@code ScdiConfig} - reload-safe, and
 * {@link #mergeMissingDefaults()} additively fills in anything missing
 * from the bundled default so a plugin update that adds new keys doesn't
 * silently no-op on an already-installed config.yml.
 */
public final class ScdeConfig {

    private final JavaPlugin plugin;
    private FileConfiguration cfg;

    public ScdeConfig(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.saveDefaultConfig();
        this.cfg = plugin.getConfig();
        mergeMissingDefaults();
        applyFamilyOverrides();
    }

    /** SCDCC's optional, generic per-key config override system (see
     * {@code dev.sacdj.scdcc.FamilyOverrideApi}) - applied in memory only
     * (never saved to disk), after defaults are merged so an override can
     * target a brand-new key too. A no-op if SCDCC isn't installed or has
     * nothing configured for "scde". */
    private void applyFamilyOverrides() {
        FamilyOverrideApi family = Bukkit.getServicesManager().load(FamilyOverrideApi.class);
        if (family == null) {
            return;
        }
        for (Map.Entry<String, Object> entry : family.overridesFor("scde").entrySet()) {
            cfg.set(entry.getKey(), entry.getValue());
        }
    }

    private void mergeMissingDefaults() {
        try (InputStream in = plugin.getResource("config.yml")) {
            if (in == null) {
                return;
            }
            YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            boolean changed = false;
            for (String key : bundled.getKeys(true)) {
                if (bundled.isConfigurationSection(key)) {
                    continue;
                }
                // ignoreDefault=true is load-bearing here: plugin.getConfig()
                // auto-layers this same bundled resource as a DEFAULTS
                // fallback, so a plain contains(key) is ALWAYS true for
                // anything in the bundled config - even a key never
                // actually written to the physical file - which made this
                // whole method a silent no-op for any key an admin never
                // touched through the GUI/commands.
                if (!cfg.contains(key, true)) {
                    cfg.set(key, bundled.get(key));
                    changed = true;
                }
            }
            if (changed) {
                plugin.saveConfig();
            }
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("Couldn't merge new config defaults: " + e.getMessage());
        }
    }

    public void reload() {
        plugin.reloadConfig();
        this.cfg = plugin.getConfig();
        mergeMissingDefaults();
        applyFamilyOverrides();
    }

    /** Raw dot-path access for the command config editor. */
    public FileConfiguration raw() {
        return cfg;
    }

    public void set(String path, Object value) {
        cfg.set(path, value);
        plugin.saveConfig();
    }

    // ---- combat ----

    public Duration combatDuration() {
        return Duration.ofMillis(cfg.getLong("combat.duration-ms", 10000));
    }

    public boolean hitTaggingEnabled() {
        return cfg.getBoolean("combat.hit-tagging-enabled", true);
    }

    /** Hitting a test dummy tags the attacker, same as hitting a real
     * player - lets the whole tag flow be tested solo. Needs SCDCC
     * installed for dummies to exist at all; see {@link
     * dev.sacdj.scde.dummy.DummyManager}. */
    public boolean dummyTagging() {
        return cfg.getBoolean("combat.dummy-tagging", true);
    }

    /** Off by default: only scde.admin players can spawn a test dummy. */
    public boolean dummyAllowPlayerSpawn() {
        return cfg.getBoolean("combat.dummy-allow-player-spawn", false);
    }

    public boolean tagAttacker() {
        return cfg.getBoolean("combat.tag-attacker", true);
    }

    public boolean tagVictim() {
        return cfg.getBoolean("combat.tag-victim", true);
    }

    public boolean pveMode() {
        return cfg.getBoolean("combat.pve-mode", false);
    }

    public boolean retagResetsTimer() {
        return cfg.getBoolean("combat.retag-resets-timer", true);
    }

    /** Whether a hit that retags (resets the timer while already tagged)
     * also gets the same brief actionbar flash a fresh tag does. */
    public boolean showRetagFlash() {
        return cfg.getBoolean("combat.show-retag-flash", true);
    }

    /** Off by default: anti-camping safety net - see {@link
     * dev.sacdj.scde.combat.SpawnKillProtectionTracker}. */
    public boolean spawnKillProtectionEnabled() {
        return cfg.getBoolean("combat.spawn-kill-protection-enabled", false);
    }

    /** How many kills by the same attacker, within the window, before the
     * victim gets protected from that attacker specifically. */
    public long spawnKillProtectionThreshold() {
        return Math.max(1, cfg.getLong("combat.spawn-kill-protection-threshold", 3));
    }

    /** Rolling window (seconds) the repeat-kill count is measured over -
     * kills older than this age out and stop counting toward the
     * threshold. */
    public long spawnKillProtectionWindowSeconds() {
        return Math.max(1, cfg.getLong("combat.spawn-kill-protection-window-seconds", 120));
    }

    /** How long (seconds), once triggered, the victim stays untaggable by
     * that specific attacker. */
    public long spawnKillProtectionDurationSeconds() {
        return Math.max(1, cfg.getLong("combat.spawn-kill-protection-duration-seconds", 30));
    }

    /** How fast the "(Tagged!)" flash alternates white/yellow, in ticks per
     * color - 1 (default) is every tick, the fastest a flash can actually
     * read as distinct colors rather than a blur. The flash always covers
     * the same ~1s total window regardless of this value; a slower
     * interval just means fewer, longer-held color swaps within it. */
    public long tagFlashIntervalTicks() {
        return Math.max(1, cfg.getLong("combat.tag-flash-interval-ticks", 3));
    }

    public boolean resetOnDeath() {
        return cfg.getBoolean("combat.reset-on-death", false);
    }

    /** Off by default: vanilla wipes all active effects on death
     * unconditionally, so a frozen effect normally gets discarded right
     * along with it rather than resurrected onto the respawned player
     * later (a free buff, not just a display glitch, if combat.reset-on-
     * death is off and the tag survives to expire naturally post-respawn).
     * On: the frozen snapshot survives death untouched instead, restored
     * normally whenever combat actually ends - an explicit opt-in for
     * servers that want death to be a non-event for this system. */
    public boolean keepEffectOnDeath() {
        return cfg.getBoolean("combat.keep-effect-on-death", false);
    }

    /** Discourages combat logging: when on (default), quitting mid-tag does
     * NOT end the tag - the countdown keeps running server-side regardless
     * of connection state, and relogging before it expires drops the
     * player right back into the same combat state, actionbar and all.
     * Only a genuinely offline expiry (timer runs out while they're still
     * disconnected) or an actual death still fully clears the tag. */
    public boolean persistTimerThroughRelog() {
        return cfg.getBoolean("combat.persist-timer-through-relog", true);
    }

    public boolean ignoreCreative() {
        return cfg.getBoolean("combat.ignore-creative", false);
    }

    public boolean rangedAttacksTag() {
        return cfg.getBoolean("combat.ranged-attacks-tag", true);
    }

    /** Snowballs deal 0 damage to players - off by default so a harmless
     * toss can't tag someone into combat the way a real hit does. */
    public boolean snowballsTag() {
        return cfg.getBoolean("combat.snowballs-tag", false);
    }

    /** Off by default: restores the old (pre-1.0-era) vanilla behavior of
     * snowballs actually dealing damage to players, not just knockback.
     * When on, the resulting real damage event handles tagging through the
     * normal PvP path - combat.snowballs-tag doesn't need to also be on. */
    public boolean snowballsDealDamage() {
        return cfg.getBoolean("combat.snowballs-deal-damage", false);
    }

    public double snowballsDamageAmount() {
        return cfg.getDouble("combat.snowballs-damage-amount", 1.0);
    }

    /** Off by default: vanilla snowballs already give a target a small
     * physics push on impact, but it's easy to miss - this is a separate,
     * explicit knockback applied in the snowball's own direction of
     * travel, independent of whether snowballs-tag/snowballs-deal-damage
     * are also on. */
    public boolean snowballsKnockback() {
        return cfg.getBoolean("combat.snowballs-knockback", false);
    }

    public double snowballsKnockbackStrength() {
        return cfg.getDouble("combat.snowballs-knockback-strength", 0.6);
    }

    public boolean teamTagAttacker() {
        return cfg.getBoolean("combat.team-tag-attacker", true);
    }

    public boolean teamTagVictim() {
        return cfg.getBoolean("combat.team-tag-victim", false);
    }

    public boolean passiveRestore() {
        return cfg.getBoolean("combat.passive-restore", true);
    }

    public long passiveRestoreIntervalTicks() {
        return Math.max(1, cfg.getLong("combat.passive-restore-interval-ticks", 20));
    }

    // ---- disabled-effects ----

    /** Resolved via {@link Registry#EFFECT} - unlike item disabling there's
     * no small canonical "everyone cares about these" set, so this is a
     * flat, fully admin-editable list rather than named booleans. Unknown/
     * misspelled entries are silently skipped rather than crashing the
     * whole config, same tolerance ScdiConfig's material/sound resolution
     * has. */
    public Set<PotionEffectType> disabledEffectTypes() {
        Set<PotionEffectType> result = new HashSet<>();
        for (String id : cfg.getStringList("disabled-effects.types")) {
            PotionEffectType type = resolveEffectType(id);
            if (type != null) {
                result.add(type);
            }
        }
        return result;
    }

    /** Raw ordered id list, for the GUI's index-based add/remove (the menu
     * needs a stable position per entry to know which one a click removed,
     * same reasoning as ScdiConfig's CustomItemRule list). */
    public List<String> disabledEffectTypeIds() {
        return new ArrayList<>(cfg.getStringList("disabled-effects.types"));
    }

    public void addDisabledEffectType(String id) {
        List<String> ids = disabledEffectTypeIds();
        if (!ids.contains(id)) {
            ids.add(id);
            set("disabled-effects.types", ids);
        }
    }

    public void removeDisabledEffectType(String id) {
        List<String> ids = disabledEffectTypeIds();
        if (ids.remove(id)) {
            set("disabled-effects.types", ids);
        }
    }

    /** 0 means "use combat.duration-ms" (the default/global timer) - reads
     * disabled-effects.duration-overrides, a list of {type, duration-ms}
     * maps, mirroring the sibling plugin's per-item *-duration-ms
     * overrides. */
    public long effectDurationOverrideMs(PotionEffectType type) {
        List<?> overrides = cfg.getList("disabled-effects.duration-overrides");
        if (overrides == null) {
            return 0;
        }
        for (Object entry : overrides) {
            if (!(entry instanceof Map<?, ?> map)) {
                continue;
            }
            Object rawType = map.get("type");
            if (rawType == null) {
                continue;
            }
            PotionEffectType entryType = resolveEffectType(rawType.toString());
            if (entryType != null && entryType.equals(type)) {
                Object rawMs = map.get("duration-ms");
                if (rawMs instanceof Number number) {
                    return number.longValue();
                }
            }
        }
        return 0;
    }

    /** 0 (default) means "disable this effect at any amplifier" - reads
     * disabled-effects.min-amplifier, a list of {type, min-amplifier}
     * maps, same shape as duration-overrides above. Amplifier is 0-indexed
     * (0 = level I, 1 = level II, ...), so min-amplifier: 1 disables only
     * Strength II and stronger, leaving Strength I alone. */
    public int effectMinAmplifier(PotionEffectType type) {
        List<?> overrides = cfg.getList("disabled-effects.min-amplifier");
        if (overrides == null) {
            return 0;
        }
        for (Object entry : overrides) {
            if (!(entry instanceof Map<?, ?> map)) {
                continue;
            }
            Object rawType = map.get("type");
            if (rawType == null) {
                continue;
            }
            PotionEffectType entryType = resolveEffectType(rawType.toString());
            if (entryType != null && entryType.equals(type)) {
                Object rawAmplifier = map.get("min-amplifier");
                if (rawAmplifier instanceof Number number) {
                    return number.intValue();
                }
            }
        }
        return 0;
    }

    /** When multiple effect types are frozen on the same player at once,
     * spread their cancel-display glyphs apart (a per-effect angular
     * offset) instead of stacking them all at the identical position. */
    public boolean effectParticleSpread() {
        return cfg.getBoolean("display.effect-particle-spread", true);
    }

    /** Off (default): one glyph floating just above the player's head per
     * frozen effect. On: several smaller glyphs distributed around the
     * player's whole body at varying heights/angles each burst, closer to
     * how a real vanilla potion effect's ambient particle cloud actually
     * looks. */
    public boolean effectParticleSwirlStyle() {
        return cfg.getBoolean("display.effect-particle-swirl-style", false);
    }

    /** On by default: each cancel-display glyph re-teleports to track the
     * player's current position for its short lifetime instead of staying
     * put where it spawned - a real potion particle cloud moves with the
     * player, not the ground it was cast on. */
    public boolean effectParticleFollowPlayer() {
        return cfg.getBoolean("display.effect-particle-follow-player", true);
    }

    /** Off by default: hides a player's own cancel-display glyphs from
     * their own client (via per-player entity visibility) while everyone
     * else nearby still sees them normally - a glyph orbiting right around
     * your own first-person camera reads as clutter, not information, the
     * way it does for someone watching you from outside. */
    public boolean hideOwnEffectParticles() {
        return cfg.getBoolean("display.effect-particle-hide-own", false);
    }

    /** Base distance (blocks) from the player's center the glyphs spawn at
     * - used both for the swirl style's scatter radius and, when
     * combined with {@link #effectParticleSpread}, the above-head style's
     * per-effect separation distance. */
    public double effectParticleRadius() {
        return cfg.getDouble("display.effect-particle-radius", 0.6);
    }

    /** Uniform size multiplier for the glyphs, regardless of style. */
    public double effectParticleScale() {
        return cfg.getDouble("display.effect-particle-scale", 0.7);
    }

    /** How often (in ticks) a fresh burst spawns for each still-frozen
     * effect - the "how often they appear" knob. */
    public long effectParticleIntervalTicks() {
        return Math.max(1, cfg.getLong("display.effect-particle-interval-ticks", 20));
    }

    /** How long (in ticks) each individual glyph instance lives before
     * disappearing - the "how long they stay" knob, shared by both
     * styles. */
    public int effectParticleLifetimeTicks() {
        return Math.max(1, cfg.getInt("display.effect-particle-lifetime-ticks", 14));
    }

    /** Floating countdown that follows above a tagged player's head - a
     * real in-world text_display entity, not the actionbar/title. On by
     * default, matching the sibling item-disabling plugin's own default
     * (which itself matches the original datapack's default). */
    public boolean showTimerTextDisplay() {
        return cfg.getBoolean("display.show-timer-text-display", true);
    }

    /** Off by default: an alternate/additional countdown display via the
     * BELOW_NAME scoreboard slot (a small number under the player's
     * nametag), same as the original datapack's own show_timer_above_head
     * setting - independent of display.show-timer-text-display above,
     * both can be on at once. BELOW_NAME is a single GLOBAL slot shared
     * by the whole server (and by every SCDI-family product, if more than
     * one has this on at once) - only turn this on in ONE product at a
     * time unless you're fine with them fighting over the slot. */
    public boolean showTimerAboveHead() {
        return cfg.getBoolean("display.show-timer-above-head", false);
    }

    /** Off by default: the floating timer display's icon keeps its own
     * fixed configured color, only the seconds phase-fade/flash - matches
     * how the actionbar already renders it. */
    public boolean timerDisplayIconFollowsPhase() {
        return cfg.getBoolean("display.timer-icon-follows-phase", false);
    }

    /** How many ticks the floating timer display smoothly glides over on
     * each reposition, instead of snapping instantly - on (3 ticks) by
     * default. 0 disables smoothing entirely. */
    public long timerDisplayTeleportDurationTicks() {
        return Math.max(0, cfg.getLong("display.timer-teleport-duration-ticks", 3));
    }

    private PotionEffectType resolveEffectType(String id) {
        String path = id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
        return Registry.EFFECT.get(NamespacedKey.minecraft(path.toLowerCase(Locale.ROOT)));
    }

    // ---- proximity ----

    public boolean proximityEnabled() {
        return cfg.getBoolean("proximity.enabled", false);
    }

    public double proximityDistance() {
        return cfg.getDouble("proximity.distance", 6.0);
    }

    public double proximityRetagDistance() {
        return cfg.getDouble("proximity.retag-distance", 6.0);
    }

    public boolean proximityRoleByMovement() {
        return cfg.getBoolean("proximity.role-by-movement", false);
    }

    public boolean teamTagProximity() {
        return cfg.getBoolean("proximity.team-tag-proximity", false);
    }

    public long proximityIntervalTicks() {
        return Math.max(1, cfg.getLong("proximity.interval-ticks", 5));
    }

    // ---- commands ----

    /** Off by default: {@code /scde config list} and {@code /scde config
     * get <key>} (read-only) stay admin-only, same as before this setting
     * existed. On lets any player run those two to see the server's
     * current settings - {@code config set} (and every other admin
     * subcommand) always stays admin-only regardless of this. */
    public boolean allowPlayerSettingsView() {
        return cfg.getBoolean("commands.allow-player-settings-view", false);
    }

    // ---- teams ----

    /** On by default. When off, /scde team is disabled entirely - lets a
     * server that already runs its own faction/party plugin turn off this
     * plugin's own built-in team system instead of the two colliding. */
    public boolean teamsEnabled() {
        return cfg.getBoolean("teams.enabled", true);
    }

    public long teamRequestTimeoutSeconds() {
        return Math.max(1, cfg.getLong("teams.request-timeout-seconds", 30));
    }

    // ---- one-shot ----

    public boolean oneShotAnnounce() {
        return cfg.getBoolean("one-shot.announce", true);
    }

    public boolean oneShotIgnoreTag() {
        return cfg.getBoolean("one-shot.ignore-tag", false);
    }

    /** Empty/unset (default) means the original built-in broadcast line -
     * any other value replaces it, with {player} substituted for the
     * victim's name. Clearing it back to blank restores the original. */
    public String oneShotMessage() {
        return cfg.getString("one-shot.message", "");
    }

    /** Empty/unset (default) means vanilla's own death message, completely
     * untouched - any other value replaces it, but ONLY for a death with
     * a player killer (a real PvP kill). {player}/{attacker} substituted
     * for the victim's/killer's name. */
    public String deathMessage() {
        return cfg.getString("death.message", "");
    }

    public boolean oneShotCooldownEnabled() {
        return cfg.getBoolean("one-shot.cooldown-enabled", false);
    }

    public long oneShotCooldownSeconds() {
        return cfg.getLong("one-shot.cooldown-seconds", 10);
    }

    public boolean oneShotNoTagAttacker() {
        return cfg.getBoolean("one-shot.no-tag-attacker-on-kill", false);
    }

    public boolean oneShotNoTagVictim() {
        return cfg.getBoolean("one-shot.no-tag-victim-on-kill", true);
    }

    /** Empty/unset (default) means no sound at all - a one-shot is
     * already loud via its broadcast message, so this is opt-in, not on
     * by default like combat/safe. Not validated against vanilla's sound
     * registry (unlike most other sound settings) - played via the raw
     * sound-key overload of playSound so a resourcepack-defined custom
     * sound event works here too, not just real vanilla sounds. */
    public String oneShotSound() {
        String id = cfg.getString("one-shot.sound", "");
        return id == null || id.isBlank() ? null : id.trim();
    }

    public float oneShotSoundPitch() {
        return (float) cfg.getDouble("one-shot.sound-pitch", 1.0);
    }

    public float oneShotSoundVolume() {
        return (float) cfg.getDouble("one-shot.sound-volume", 1.0);
    }

    /** Off (default): only players near the victim's death location hear
     * it, like a normal world sound. On: every online player hears it
     * regardless of distance, matching how the kill broadcast itself is
     * already server-wide. */
    public boolean oneShotSoundGlobal() {
        return cfg.getBoolean("one-shot.sound-global", false);
    }

    // ---- sounds ----

    /** Raw sound key, not validated against vanilla's sound registry -
     * played via the raw sound-key overload of playSound, so a
     * resourcepack-defined custom sound event works here too, not just a
     * real vanilla sound. An invalid/unknown key just plays nothing
     * client-side instead of falling back to a default sound. */
    public String combatSound() {
        return cfg.getString("sounds.combat", "block.conduit.deactivate").trim();
    }

    public float combatPitch() {
        return (float) cfg.getDouble("sounds.combat-pitch", 2.0);
    }

    public float combatVolume() {
        return (float) cfg.getDouble("sounds.combat-volume", 1.0);
    }

    public String safeSound() {
        return cfg.getString("sounds.safe", "block.beacon.activate").trim();
    }

    public float safePitch() {
        return (float) cfg.getDouble("sounds.safe-pitch", 2.0);
    }

    public float safeVolume() {
        return (float) cfg.getDouble("sounds.safe-volume", 1.0);
    }

    /** Off by default: a retag (a hit while already tagged that resets the
     * timer) only gets the actionbar flash, no sound, same as before this
     * setting existed - on adds a distinct sound for it too. */
    public boolean playRetagSound() {
        return cfg.getBoolean("sounds.play-retag-sound", false);
    }

    public String retagSound() {
        return cfg.getString("sounds.retag", "block.note_block.bit").trim();
    }

    public float retagPitch() {
        return (float) cfg.getDouble("sounds.retag-pitch", 1.5);
    }

    public float retagVolume() {
        return (float) cfg.getDouble("sounds.retag-volume", 1.0);
    }

    // ---- display ----

    public boolean showActionBar() {
        return cfg.getBoolean("display.actionbar", true);
    }

    public boolean showDisabledText() {
        return cfg.getBoolean("display.show-disabled-text", true);
    }

    /** Full control over the actionbar sentence's wording/word order,
     * beyond just the icon/color/suffix-toggle pieces. Placeholders:
     * {icon} (pre-colored icon glyph), {phase} (a raw color code matching
     * the current red/gold/yellow countdown fade - applies to whatever
     * follows it in the template, same as any other color code), {seconds}
     * (the plain remaining-seconds number), {disabled-text} (" - effects
     * disabled", or empty when display.show-disabled-text is off). The
     * default reproduces today's exact wording. */
    public String actionbarFormat() {
        return cfg.getString("display.actionbar-format", "{icon} {phase}In Combat{disabled-text} ({seconds}s)");
    }

    /** Same placeholders as {@link #actionbarFormat}, for the compact
     * fragment shown in SCDCC's combined actionbar instead of the full
     * sentence. */
    public String actionbarFamilyFormat() {
        return cfg.getString("display.actionbar-family-format", "{icon} {phase}{seconds}s");
    }

    public boolean showTitleOnTag() {
        return cfg.getBoolean("display.title-on-tag", true);
    }

    /** Off by default: the fresh-tag actionbar flash uses the literal text
     * "(Tagged!) " as its prefix, same as before this setting existed. On
     * replaces it with {@link #tagFlashSymbol}, which reads much more
     * compact in a combined actionbar where two or three products' own
     * "(Tagged!) " prefixes would otherwise all show at once. */
    public boolean tagFlashUseSymbol() {
        return cfg.getBoolean("display.tag-flash-use-symbol", false);
    }

    public String tagFlashSymbol() {
        String symbol = cfg.getString("display.tag-flash-symbol", "⚔");
        return symbol == null || symbol.isBlank() ? "⚔" : symbol;
    }

    /** Fade-in/stay/fade-out for the fresh-tag title popup, in ms - Bukkit's
     * own Title.Times.times() defaults (0/1000/250) hardcoded until now. */
    public long titleFadeInMs() {
        return Math.max(0, cfg.getLong("display.title-fade-in-ms", 0));
    }

    public long titleStayMs() {
        return Math.max(0, cfg.getLong("display.title-stay-ms", 1000));
    }

    public long titleFadeOutMs() {
        return Math.max(0, cfg.getLong("display.title-fade-out-ms", 250));
    }

    /** Fixed color for the "✦" icon specifically, independent of the red/
     * gold/yellow phase-fade applied to the countdown digits next to it -
     * default AQUA to visually distinguish from the sibling item-disabling
     * plugin's default GOLD, particularly useful once both icons show
     * together in a combined actionbar (see SCDCC). {@code
     * net.md_5.bungee.api.ChatColor} specifically - matches what
     * CombatManager's legacy-text building already needs directly. */
    public net.md_5.bungee.api.ChatColor actionbarIconColor() {
        try {
            return net.md_5.bungee.api.ChatColor.valueOf(
                    cfg.getString("display.icon-color", "AQUA").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return net.md_5.bungee.api.ChatColor.AQUA;
        }
    }

    /** The glyph itself, independent of {@link #actionbarIconColor}. */
    public String actionbarIcon() {
        String icon = cfg.getString("display.icon", "✦");
        return icon == null || icon.isEmpty() ? "✦" : icon;
    }

    private static Sound soundOrNull(String key) {
        String path = key.startsWith("minecraft:") ? key.substring("minecraft:".length()) : key;
        Sound sound = Registry.SOUNDS.get(NamespacedKey.minecraft(path));
        return sound != null ? sound : Sound.BLOCK_NOTE_BLOCK_BIT;
    }
}
