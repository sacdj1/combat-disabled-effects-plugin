package dev.sacdj.scde.combat;

import dev.sacdj.scdcc.FamilyOneShotApi;
import dev.sacdj.scde.config.ScdeConfig;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "One-shot" = a player's first hit of a fresh encounter (not already tagged
 * going in) is also the killing blow. Same pattern as the sibling
 * item-disabling plugin's own OneShotTracker.
 *
 * <p>Every public method first checks for SCDCC's {@link FamilyOneShotApi}
 * (lazy ServicesManager lookup, never cached) and forwards to it when
 * present, so a hit via SCDI (installed alongside this) still counts
 * toward the same fresh-encounter state, and the announcement/cooldown
 * config comes from SCDCC's own config.yml instead of this plugin's.
 * Falls back to this class's own local tracking when SCDCC isn't
 * installed - a server running only SCDE still gets one-shot detection.
 */
public final class OneShotTracker {

    private final ScdeConfig config;

    private final Map<UUID, Boolean> freshEncounter = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastCombatEndMillis = new ConcurrentHashMap<>();

    public OneShotTracker(ScdeConfig config) {
        this.config = config;
    }

    private FamilyOneShotApi family() {
        return Bukkit.getServicesManager().load(FamilyOneShotApi.class);
    }

    /**
     * Called for every player-vs-player hit, victim's side.
     *
     * @param victimWasTagged whether the victim was already tagged going
     *                        INTO this specific hit (before this hit's own
     *                        tagging is applied)
     * @param postDamageHealth victim's health after this hit's damage is
     *                         subtracted, computed by the caller since the
     *                         event fires before Bukkit applies it
     * @return true if this hit was announced as a one-shot
     */
    public boolean onPlayerHit(Player victim, Player attacker, boolean victimWasTagged, double postDamageHealth) {
        FamilyOneShotApi family = family();
        if (family != null) {
            return family.onPlayerHit(victim, attacker, victimWasTagged, postDamageHealth);
        }

        boolean ignoreTag = config.oneShotIgnoreTag();
        if (!ignoreTag) {
            if (victimWasTagged) {
                return false;
            }
            // only a fresh, untagged encounter's FIRST hit is eligible - the
            // very first hit (even a non-lethal one) permanently consumes
            // this slot for the rest of the encounter. With ignoreTag on,
            // this whole gate is skipped instead, so every hit stays
            // eligible - otherwise ignoreTag would only ever matter on a
            // player's literal first hit ever taken, making it a no-op in
            // practice for the "already mid-fight" scenario it exists for.
            boolean isFreshHit = freshEncounter.putIfAbsent(victim.getUniqueId(), Boolean.FALSE) == null;
            if (!isFreshHit) {
                return false;
            }
        }

        if (postDamageHealth > 0) {
            return false;
        }
        if (!config.oneShotAnnounce()) {
            return false;
        }
        if (config.oneShotCooldownEnabled()) {
            Long lastEnd = lastCombatEndMillis.get(victim.getUniqueId());
            if (lastEnd != null) {
                long elapsedSeconds = (System.currentTimeMillis() - lastEnd) / 1000;
                if (elapsedSeconds < config.oneShotCooldownSeconds()) {
                    return false;
                }
            }
        }

        announce(victim, attacker);
        return true;
    }

    /** Fresh-encounter boundary - lets the next encounter's first hit count
     * again. */
    public void onCombatEnd(Player player) {
        FamilyOneShotApi family = family();
        if (family != null) {
            family.onCombatEnd(player);
            return;
        }
        freshEncounter.remove(player.getUniqueId());
        lastCombatEndMillis.put(player.getUniqueId(), System.currentTimeMillis());
    }

    /** A real death is always a fresh-encounter boundary, independent of
     * combat-end (e.g. reset-on-death off but the player still died). */
    public void onDeath(Player player) {
        FamilyOneShotApi family = family();
        if (family != null) {
            family.onDeath(player);
            return;
        }
        freshEncounter.remove(player.getUniqueId());
    }

    private void announce(Player victim, Player attacker) {
        Bukkit.broadcastMessage(oneShotMessage(victim, attacker));
        String sound = config.oneShotSound();
        if (sound == null) {
            return;
        }
        if (config.oneShotSoundGlobal()) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.playSound(online.getLocation(), sound, config.oneShotSoundVolume(), config.oneShotSoundPitch());
            }
        } else {
            victim.getWorld().playSound(victim.getLocation(), sound, config.oneShotSoundVolume(), config.oneShotSoundPitch());
        }
    }

    /** Blank (default) keeps the original built-in line - any other value
     * is used as-is with {@code &}-color codes translated and {@code
     * {player}}/{@code {attacker}} substituted for the victim's/
     * attacker's name. No GUI field for this (product decision: one-shot
     * settings stay text-config-only here, SCDI/SCDCC own the GUI) but
     * still fully usable via config.yml. */
    private String oneShotMessage(Player victim, Player attacker) {
        String template = config.oneShotMessage();
        if (template.isBlank()) {
            return ChatColor.RED + "✦ " + ChatColor.RESET + victim.getName()
                    + ChatColor.GRAY + " was " + ChatColor.RED + "" + ChatColor.BOLD + "ONE-SHOT" + ChatColor.RESET + ChatColor.GRAY + "!";
        }
        return org.bukkit.ChatColor.translateAlternateColorCodes('&',
                template.replace("{player}", victim.getName()).replace("{attacker}", attacker.getName()));
    }
}
