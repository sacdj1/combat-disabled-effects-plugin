package dev.sacdj.scde.menu;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.dummy.DummyManager;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.UUID;

/** Per-dummy management for ONE specific dummy, identified by UUID (not
 * held directly - the entity is re-resolved fresh on every open/click, so
 * this stays correct even if the dummy despawns/is removed by someone
 * else while this menu is open). */
public final class DummyDetailMenu implements MenuScreen {

    private final ScdeConfig config;
    private final ChatInputManager chatInput;
    private final DummyManager dummies;
    private final UUID dummyId;

    public DummyDetailMenu(ScdeConfig config, ChatInputManager chatInput, DummyManager dummies, UUID dummyId) {
        this.config = config;
        this.chatInput = chatInput;
        this.dummies = dummies;
        this.dummyId = dummyId;
    }

    private Mannequin resolve() {
        Entity entity = Bukkit.getEntity(dummyId);
        return entity instanceof Mannequin mannequin ? mannequin : null;
    }

    @Override
    public Inventory build(Player player) {
        ScdeMenuHolder holder = new ScdeMenuHolder(this);
        Inventory inv = Bukkit.createInventory(holder, 27, "Dummy");
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, MenuItems.filler());
        }
        inv.setItem(0, MenuItems.nav(Material.ARROW, "<- Back"));
        Mannequin dummy = resolve();
        if (dummy == null) {
            inv.setItem(13, MenuItems.nav(Material.BARRIER, "Gone",
                    "This dummy no longer exists - go back and refresh the list."));
            return inv;
        }
        inv.setItem(11, MenuItems.toggle("Invincible", dummies.isInvincible(dummy)));
        inv.setItem(13, MenuItems.toggle("Pinned", dummies.isPinned(dummy),
                "Snaps back to its spawn location instead of", "being knocked around by hits."));
        inv.setItem(15, MenuItems.nav(Material.BARRIER, "Remove", "Despawns this dummy immediately."));
        return inv;
    }

    @Override
    public void onClick(Player player, int slot, MenuManager manager) {
        if (slot == 0) {
            manager.open(player, new DummyListMenu(config, chatInput, dummies));
            return;
        }
        Mannequin dummy = resolve();
        if (dummy == null) {
            player.sendMessage(ChatColor.RED + "That dummy no longer exists.");
            manager.open(player, new DummyListMenu(config, chatInput, dummies));
            return;
        }
        switch (slot) {
            case 11 -> {
                dummies.setInvincible(dummy, !dummies.isInvincible(dummy));
                manager.open(player, new DummyDetailMenu(config, chatInput, dummies, dummyId));
            }
            case 13 -> {
                dummies.setPinned(dummy, !dummies.isPinned(dummy));
                manager.open(player, new DummyDetailMenu(config, chatInput, dummies, dummyId));
            }
            case 15 -> {
                dummies.remove(dummy);
                player.sendMessage(ChatColor.GREEN + "Dummy removed.");
                manager.open(player, new DummyListMenu(config, chatInput, dummies));
            }
            default -> {
            }
        }
    }
}
