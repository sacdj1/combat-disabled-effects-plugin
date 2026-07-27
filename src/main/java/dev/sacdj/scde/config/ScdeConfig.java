package dev.sacdj.scde.config;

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
                if (!cfg.contains(key)) {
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

    public boolean resetOnDeath() {
        return cfg.getBoolean("combat.reset-on-death", false);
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
        ids.add(id);
        set("disabled-effects.types", ids);
    }

    public void removeDisabledEffectType(int index) {
        List<String> ids = disabledEffectTypeIds();
        if (index < 0 || index >= ids.size()) {
            return;
        }
        ids.remove(index);
        set("disabled-effects.types", ids);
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

    // ---- teams ----

    public long teamRequestTimeoutSeconds() {
        return Math.max(1, cfg.getLong("teams.request-timeout-seconds", 30));
    }

    // ---- sounds ----

    public Sound combatSound() {
        return soundOrNull(cfg.getString("sounds.combat", "block.note_block.bit"));
    }

    public float combatPitch() {
        return (float) cfg.getDouble("sounds.combat-pitch", 0.5);
    }

    public float combatVolume() {
        return (float) cfg.getDouble("sounds.combat-volume", 1.0);
    }

    public Sound safeSound() {
        return soundOrNull(cfg.getString("sounds.safe", "block.note_block.bit"));
    }

    public float safePitch() {
        return (float) cfg.getDouble("sounds.safe-pitch", 1.0);
    }

    public float safeVolume() {
        return (float) cfg.getDouble("sounds.safe-volume", 1.0);
    }

    // ---- display ----

    public boolean showActionBar() {
        return cfg.getBoolean("display.actionbar", true);
    }

    public boolean showDisabledText() {
        return cfg.getBoolean("display.show-disabled-text", true);
    }

    public boolean showTitleOnTag() {
        return cfg.getBoolean("display.title-on-tag", true);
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

    private static Sound soundOrNull(String key) {
        String path = key.startsWith("minecraft:") ? key.substring("minecraft:".length()) : key;
        Sound sound = Registry.SOUNDS.get(NamespacedKey.minecraft(path));
        return sound != null ? sound : Sound.BLOCK_NOTE_BLOCK_BIT;
    }
}
