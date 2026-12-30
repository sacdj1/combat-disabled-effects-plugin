package dev.sacdj.scde.menu;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class MenuManager implements Listener {

    private final JavaPlugin plugin;
    private BukkitTask refreshTask;

    public MenuManager(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** Every screen's contents are only ever computed once, at open time -
     * without this, a menu left open while someone else changes the same
     * setting elsewhere (another admin's GUI, /scde config set, a second
     * click in a different window) silently goes stale until it's closed
     * and reopened. Re-rebuilds and re-applies just the ItemStack contents
     * (not a fresh openInventory call - that would flicker/reset scroll)
     * for every currently-open menu, on a plain 1/sec cadence. */
    public void start() {
        refreshTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::refreshOpenMenus, 20L, 20L);
    }

    public void stop() {
        if (refreshTask != null) {
            refreshTask.cancel();
        }
    }

    private void refreshOpenMenus() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top.getHolder() instanceof ScdeMenuHolder holder) {
                Inventory fresh = holder.screen().build(player);
                top.setContents(fresh.getContents());
            }
        }
    }

    public void open(Player player, MenuScreen screen) {
        Inventory inventory = screen.build(player);
        if (inventory.getHolder() instanceof ScdeMenuHolder holder) {
            holder.setInventory(inventory);
        }
        player.openInventory(inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof ScdeMenuHolder holder)) {
            return;
        }
        // it's our GUI - always cancel movement, this is a read/click-only
        // menu, not a place to store or take items.
        event.setCancelled(true);
        if (event.getClickedInventory() != event.getInventory()) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        int slot = event.getSlot();
        plugin.getServer().getScheduler().runTask(plugin, () -> holder.screen().onClick(player, slot, this));
    }

    /** Click-and-drag (spreading a held item across multiple slots) is a
     * separate event from {@link InventoryClickEvent} - without this it
     * would slip past the click cancellation above and still let a player
     * drop items into the menu. */
    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof ScdeMenuHolder) {
            event.setCancelled(true);
        }
    }
}
