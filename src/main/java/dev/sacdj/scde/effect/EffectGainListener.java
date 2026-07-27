package dev.sacdj.scde.effect;

import dev.sacdj.scde.combat.CombatManager;
import dev.sacdj.scde.config.ScdeConfig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPotionEffectEvent;

/** Blocks GAINING a disabled-list effect while tagged - {@link
 * EffectManager} handles the other half (stripping what a player already
 * has the instant they get tagged, and restoring it later). Only acts on
 * {@link EntityPotionEffectEvent.Action#ADDED}/{@code CHANGED} - never
 * {@code REMOVED}/{@code CLEARED}, which are effects ENDING, not being
 * gained; cancelling those would trap an unrelated, non-disabled effect
 * from ever expiring naturally. Uses {@link
 * EntityPotionEffectEvent#getModifiedType()} rather than
 * {@code getNewEffect().getType()}, which is null for some actions. */
public final class EffectGainListener implements Listener {

    private final CombatManager combat;
    private final ScdeConfig config;

    public EffectGainListener(CombatManager combat, ScdeConfig config) {
        this.combat = combat;
        this.config = config;
    }

    @EventHandler(ignoreCancelled = true)
    public void onEffectChange(EntityPotionEffectEvent event) {
        EntityPotionEffectEvent.Action action = event.getAction();
        if (action != EntityPotionEffectEvent.Action.ADDED && action != EntityPotionEffectEvent.Action.CHANGED) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || !combat.isTagged(player)) {
            return;
        }
        if (config.disabledEffectTypes().contains(event.getModifiedType())) {
            event.setCancelled(true);
        }
    }
}
