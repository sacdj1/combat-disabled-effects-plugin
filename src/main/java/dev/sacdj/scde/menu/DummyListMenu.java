package dev.sacdj.scde.menu;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.dummy.DummyManager;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/** Every currently-spawned dummy (server-wide, not just this player's own),
 * one clickable icon each - click opens {@link DummyDetailMenu} for
 * per-dummy invincible/pinned toggles and removal. */
public final class DummyListMenu implements MenuScreen {

    private final ScdeConfig config;
    private final ChatInputManager chatInput;
    private final DummyManager dummies;
    private final List<Mannequin> current;

    public DummyListMenu(ScdeConfig config, ChatInputManager chatInput, DummyManager dummies) {
        this.config = config;
        this.chatInput = chatInput;
        this.dummies = dummies;
        this.current = dummies.currentDummies();
    }

    @Override
    public Inventory build(Player player) {
        ScdeMenuHolder holder = new ScdeMenuHolder(this);
        Inventory inv = Bukkit.createInventory(holder, 54, "Manage Dummies");
        for (int i = 0; i < 54; i++) {
            inv.setItem(i, MenuItems.filler());
        }
        inv.setItem(0, MenuItems.nav(Material.ARROW, "<- Back"));

        int slot = 9;
        for (Mannequin dummy : current) {
            if (slot >= 54) {
                break;
            }
            inv.setItem(slot, dummyItem(dummy));
            slot++;
        }
        return inv;
    }

    @Override
    public void onClick(Player player, int slot, MenuManager manager) {
        if (slot == 0) {
            manager.open(player, new MainMenu(config, chatInput));
            return;
        }
        int index = slot - 9;
        if (index < 0 || index >= current.size()) {
            return;
        }
        manager.open(player, new DummyDetailMenu(config, chatInput, dummies, current.get(index).getUniqueId()));
    }

    private ItemStack dummyItem(Mannequin dummy) {
        boolean invincible = dummies.isInvincible(dummy);
        boolean pinned = dummies.isPinned(dummy);
        ItemStack item = new ItemStack(Material.ARMOR_STAND);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.AQUA + "Dummy " + ChatColor.GRAY
                + "@ " + dummy.getLocation().getBlockX() + ", " + dummy.getLocation().getBlockY() + ", " + dummy.getLocation().getBlockZ());
        meta.setLore(List.of(
                (invincible ? ChatColor.GREEN : ChatColor.DARK_GRAY) + "Invincible" + (invincible ? "✓" : "✗"),
                (pinned ? ChatColor.GREEN : ChatColor.DARK_GRAY) + "Pinned" + (pinned ? "✓" : "✗"),
                ChatColor.DARK_GRAY + "Click to manage."));
        item.setItemMeta(meta);
        return item;
    }
}
