package dev.sacdj.scde.dummy;

import dev.sacdj.scdcc.FamilyDummyApi;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.List;

/**
 * Test-dummy support for SCDE - unlike the sibling item-disabling plugin,
 * this was never a standalone SCDE feature, so there's no local fallback
 * here: every method just forwards to SCDCC's shared {@link
 * FamilyDummyApi} when present (looked up fresh every time, never
 * cached), or reports it's unavailable when SCDCC isn't installed. A
 * server running only SCDE gets dummy testing as soon as SCDCC is added,
 * with no SCDE-side config to duplicate ({@code dummy.*} lives in
 * SCDCC's own config.yml).
 */
public final class DummyManager {

    private FamilyDummyApi family() {
        return Bukkit.getServicesManager().load(FamilyDummyApi.class);
    }

    public boolean available() {
        return family() != null;
    }

    public boolean isDummy(Entity entity) {
        FamilyDummyApi family = family();
        return family != null && family.isDummy(entity);
    }

    public List<Mannequin> currentDummies() {
        FamilyDummyApi family = family();
        return family != null ? family.currentDummies() : List.of();
    }

    /** @return an error message, or null on success. */
    public String spawn(Player requester) {
        FamilyDummyApi family = family();
        if (family == null) {
            return "Test dummies need SCDCC (Combat Disable/Cooldown Core) installed alongside SCDE.";
        }
        return family.spawn(requester);
    }

    public void remove(Mannequin dummy) {
        FamilyDummyApi family = family();
        if (family != null) {
            family.remove(dummy);
        }
    }

    public int removeAll() {
        FamilyDummyApi family = family();
        return family != null ? family.removeAll() : 0;
    }

    public void setInvincible(Mannequin dummy, boolean invincible) {
        FamilyDummyApi family = family();
        if (family != null) {
            family.setInvincible(dummy, invincible);
        }
    }

    public boolean isInvincible(Mannequin dummy) {
        FamilyDummyApi family = family();
        return family != null && family.isInvincible(dummy);
    }

    public void setPinned(Mannequin dummy, boolean pinned) {
        FamilyDummyApi family = family();
        if (family != null) {
            family.setPinned(dummy, pinned);
        }
    }

    public boolean isPinned(Mannequin dummy) {
        FamilyDummyApi family = family();
        return family != null && family.isPinned(dummy);
    }

    public void handleDamage(Mannequin dummy, EntityDamageEvent event) {
        FamilyDummyApi family = family();
        if (family != null) {
            family.handleDamage(dummy, event);
        }
    }
}
