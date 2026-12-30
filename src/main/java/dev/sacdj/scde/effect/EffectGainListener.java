package dev.sacdj.scde.effect;

import dev.sacdj.scde.combat.CombatManager;
import dev.sacdj.scde.config.ScdeConfig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.potion.PotionEffect;

/** Intercepts GAINING a disabled-list effect while tagged - {@link
 * EffectManager} handles the other half (stripping what a player already
 * has the instant they get tagged, and restoring it later). Rather than
 * just cancelling the gain outright (which used to silently nullify it -
 * a splash potion thrown at a tagged player never applied at all, not even
 * after combat ended), this captures the incoming effect via {@link
 * EffectManager#freezeIncoming} first, THEN cancels - it applies for real
 * once combat ends, same as an effect the player already had before
 * getting tagged. Only acts on {@link EntityPotionEffectEvent.Action#ADDED}/
 * {@code CHANGED} - never {@code REMOVED}/{@code CLEARED}, which are
 * effects ENDING, not being gained; cancelling those would trap an
 * unrelated, non-disabled effect from ever expiring naturally. Uses {@link
 * EntityPotionEffectEvent#getModifiedType()} rather than
 * {@code getNewEffect().getType()}, which is null for some actions. */
public final class EffectGainListener implements Listener {

    private final CombatManager combat;
    private final EffectManager effects;
    private final ScdeConfig config;

    public EffectGainListener(CombatManager combat, EffectManager effects, ScdeConfig config) {
        this.combat = combat;
        this.effects = effects;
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
        if (!config.disabledEffectTypes().contains(event.getModifiedType())) {
            return;
        }
        PotionEffect incoming = event.getNewEffect();
        // disabled-effects.min-amplifier lets a server disable only the
        // strong tiers (e.g. Strength II+) - below that threshold, this
        // isn't a disabled gain at all, so leave the event uncancelled.
        if (incoming == null || incoming.getAmplifier() < config.effectMinAmplifier(event.getModifiedType())) {
            return;
        }
        event.setCancelled(true);
        effects.freezeIncoming(player, incoming);
    }
}
