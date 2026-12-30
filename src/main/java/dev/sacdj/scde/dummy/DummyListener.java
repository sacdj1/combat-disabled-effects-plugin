package dev.sacdj.scde.dummy;

import dev.sacdj.scde.combat.CombatManager;
import dev.sacdj.scde.config.ScdeConfig;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

/** Routes any damage a dummy takes into {@link DummyManager}'s (SCDCC-
 * backed) handling, same pattern as the sibling item-disabling plugin's
 * own DummyListener. Also handles combat.dummy-tagging (hitting a dummy
 * tags the attacker via SCDE's own CombatManager, same as hitting a real
 * player would) directly here rather than in {@link
 * dev.sacdj.scde.combat.CombatListener} - {@link DummyManager#handleDamage}
 * always cancels the event, and CombatListener's handlers are
 * ignoreCancelled, so by the time they'd see it, it's too late. */
public final class DummyListener implements Listener {

    private final DummyManager dummies;
    private final CombatManager combat;
    private final ScdeConfig config;

    public DummyListener(DummyManager dummies, CombatManager combat, ScdeConfig config) {
        this.dummies = dummies;
        this.combat = combat;
        this.config = config;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Mannequin dummy) || !dummies.isDummy(dummy)) {
            return;
        }
        if (config.dummyTagging() && config.hitTaggingEnabled() && event instanceof EntityDamageByEntityEvent byEntity) {
            Player attacker = resolveAttacker(byEntity.getDamager());
            if (attacker != null && !(config.ignoreCreative() && attacker.getGameMode() == GameMode.CREATIVE)) {
                combat.tag(attacker);
            }
        }
        dummies.handleDamage(dummy, event);
    }

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        return null;
    }
}
