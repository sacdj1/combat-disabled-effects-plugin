package dev.sacdj.scde.menu;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.Locale;

/** The list of potion effect types suppressed while tagged - a real,
 * unlimited list, same "click an entry to remove it, + Add prompts chat"
 * pattern as the sibling item-disabling plugin's CustomItemsMenu. */
public final class DisabledEffectsMenu implements MenuScreen {

    private final ScdeConfig config;
    private final ChatInputManager chatInput;
    private final List<String> ids;

    public DisabledEffectsMenu(ScdeConfig config, ChatInputManager chatInput) {
        this.config = config;
        this.chatInput = chatInput;
        this.ids = config.disabledEffectTypeIds();
    }

    @Override
    public Inventory build(Player player) {
        ScdeMenuHolder holder = new ScdeMenuHolder(this);
        Inventory inv = Bukkit.createInventory(holder, 54, "Disabled Effects");
        for (int i = 0; i < 54; i++) {
            inv.setItem(i, MenuItems.filler());
        }
        inv.setItem(0, MenuItems.nav(Material.ARROW, "<- Back"));
        inv.setItem(4, addButton());

        int slot = 9;
        for (String id : ids) {
            if (slot >= 54) {
                break;
            }
            inv.setItem(slot, effectItem(id));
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
        if (slot == 4) {
            player.closeInventory();
            player.sendMessage(ChatColor.YELLOW + "Type an effect id (e.g. \"speed\", \"invisibility\"):");
            chatInput.awaitInput(player, input -> {
                String id = input.trim().toLowerCase(Locale.ROOT);
                if (resolve(id) == null) {
                    player.sendMessage(ChatColor.RED + "Unknown effect: " + id);
                } else {
                    config.addDisabledEffectType(id);
                    player.sendMessage(ChatColor.GREEN + "Added.");
                }
                manager.open(player, new DisabledEffectsMenu(config, chatInput));
            });
            return;
        }
        int index = slot - 9;
        if (index >= 0 && index < ids.size()) {
            config.removeDisabledEffectType(index);
            player.sendMessage(ChatColor.GREEN + "Removed.");
            manager.open(player, new DisabledEffectsMenu(config, chatInput));
        }
    }

    private PotionEffectType resolve(String id) {
        return Registry.EFFECT.get(NamespacedKey.minecraft(id));
    }

    private ItemStack addButton() {
        ItemStack item = new ItemStack(Material.EMERALD);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.GREEN + "+ Add effect");
        meta.setLore(List.of(
                ChatColor.DARK_GRAY + "Click, then type an effect id in chat:",
                ChatColor.DARK_GRAY + "e.g. \"speed\", \"invisibility\""));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack effectItem(String id) {
        PotionEffectType type = resolve(id);
        ItemStack item = new ItemStack(type != null ? Material.POTION : Material.BARRIER);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.AQUA + id + (type == null ? ChatColor.RED + " (unresolved)" : ""));
        meta.setLore(List.of(ChatColor.DARK_GRAY + "Click to remove."));
        item.setItemMeta(meta);
        return item;
    }
}
