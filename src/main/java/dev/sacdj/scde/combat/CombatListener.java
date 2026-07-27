package dev.sacdj.scde.combat;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.effect.EffectManager;
import dev.sacdj.scde.team.TeamManager;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Translates real PvP damage into tag calls, same pattern as the sibling
 * item-disabling plugin's CombatListener. Unlike that plugin, SCDE needs no
 * pre-death item-restore race (nothing here is at risk of dropping on
 * death the way an item is) - death instead needs its OWN explicit
 * handling, since vanilla wipes all active effects unconditionally on
 * death regardless of anything this plugin does; see {@link #onDeath}. */
public final class CombatListener implements Listener {

    private final ScdeConfig config;
    private final CombatManager combat;
    private final EffectManager effects;
    private final TeamManager teams;

    public CombatListener(ScdeConfig config, CombatManager combat, EffectManager effects, TeamManager teams) {
        this.config = config;
        this.combat = combat;
        this.effects = effects;
        this.teams = teams;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Entity victimEntity = event.getEntity();
        Entity rawDamager = event.getDamager();
        Entity attackerEntity = rawDamager instanceof Projectile projectile
                ? asEntity(projectile.getShooter())
                : rawDamager;

        boolean isRanged = rawDamager instanceof Projectile;
        if (isRanged && !config.rangedAttacksTag()) {
            return;
        }
        // snowballs deal 0 damage to players - a harmless toss shouldn't be
        // able to tag someone into combat the same way a real hit does, so
        // this defaults off (excluded) rather than needing an admin to find
        // and disable it after the fact.
        if (rawDamager instanceof Snowball && !config.snowballsTag()) {
            return;
        }

        boolean victimIsPlayer = victimEntity instanceof Player;
        boolean attackerIsPlayer = attackerEntity instanceof Player;

        if (victimIsPlayer && attackerIsPlayer) {
            if (!config.hitTaggingEnabled()) {
                return;
            }
            Player victim = (Player) victimEntity;
            Player attacker = (Player) attackerEntity;

            boolean sameTeam = teams.sameTeam(victim, attacker);
            boolean victimGate = sameTeam ? config.teamTagVictim() : config.tagVictim();
            boolean attackerGate = sameTeam ? config.teamTagAttacker() : config.tagAttacker();

            if (victimGate) {
                maybeTag(victim);
            }
            if (attackerGate) {
                maybeTag(attacker);
            }
            return;
        }

        if (!config.hitTaggingEnabled() || !config.pveMode()) {
            return;
        }

        if (victimIsPlayer) {
            maybeTag((Player) victimEntity);
        } else if (attackerIsPlayer) {
            maybeTag((Player) attackerEntity);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        // vanilla wipes all active effects on death unconditionally - the
        // frozen set must be discarded, never reapplied, regardless of
        // reset-on-death (see EffectManager#discardOnDeath's own doc for
        // the free-buff-after-respawn bug this avoids).
        effects.discardOnDeath(player);
        if (config.resetOnDeath() && combat.isTagged(player)) {
            combat.releaseAfterDeath(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // NOT the same as death - potion effects are part of the player's
        // saved NBT and persist across a relog. NOT the normal release()
        // either, though - a player mid-disconnect isn't somewhere to trust
        // an immediate addPotionEffect() landing in what actually gets
        // saved (see EffectManager#stashForRelog); releaseOnQuit stashes
        // instead, reapplied on their next join.
        combat.releaseOnQuit(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        effects.reapplyStashed(event.getPlayer());
    }

    private void maybeTag(Player player) {
        if (config.ignoreCreative() && player.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        combat.tag(player);
    }

    private static Entity asEntity(org.bukkit.projectiles.ProjectileSource source) {
        return source instanceof Entity entity ? entity : null;
    }
}
