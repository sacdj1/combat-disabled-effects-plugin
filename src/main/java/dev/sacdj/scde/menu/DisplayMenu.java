package dev.sacdj.scde.menu;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

public final class DisplayMenu implements MenuScreen {

    private final ScdeConfig config;
    private final ChatInputManager chatInput;

    public DisplayMenu(ScdeConfig config, ChatInputManager chatInput) {
        this.config = config;
        this.chatInput = chatInput;
    }

    @Override
    public Inventory build(Player player) {
        ScdeMenuHolder holder = new ScdeMenuHolder(this);
        Inventory inv = Bukkit.createInventory(holder, 27, "Display");
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, MenuItems.filler());
        }
        inv.setItem(0, MenuItems.nav(Material.ARROW, "<- Back"));
        inv.setItem(9, MenuItems.toggle("Actionbar countdown", config.showActionBar()));
        inv.setItem(10, MenuItems.toggle("Show disabled text", config.showDisabledText(),
                "Appends \"- effects disabled\" to the actionbar countdown."));
        inv.setItem(11, MenuItems.toggle("Title on tag", config.showTitleOnTag()));
        inv.setItem(12, MenuItems.editable(Material.NAME_TAG, "Icon color",
                config.raw().getString("display.icon-color", "AQUA"),
                "Fixed color for the ✦ icon, independent of the countdown's own fade."));
        return inv;
    }

    @Override
    public void onClick(Player player, int slot, MenuManager manager) {
        switch (slot) {
            case 0 -> manager.open(player, new MainMenu(config, chatInput));
            case 9 -> toggleAndRefresh(player, manager, "display.actionbar", config.showActionBar());
            case 10 -> toggleAndRefresh(player, manager, "display.show-disabled-text", config.showDisabledText());
            case 11 -> toggleAndRefresh(player, manager, "display.title-on-tag", config.showTitleOnTag());
            case 12 -> {
                player.closeInventory();
                player.sendMessage(ChatColor.YELLOW + "Type a color name (e.g. AQUA, GOLD, RED, LIGHT_PURPLE):");
                chatInput.awaitInput(player, input -> {
                    try {
                        ChatColor.valueOf(input.trim().toUpperCase(java.util.Locale.ROOT));
                        config.set("display.icon-color", input.trim().toUpperCase(java.util.Locale.ROOT));
                        player.sendMessage(ChatColor.GREEN + "Updated.");
                    } catch (IllegalArgumentException e) {
                        player.sendMessage(ChatColor.RED + "Unknown color name - unchanged.");
                    }
                    manager.open(player, new DisplayMenu(config, chatInput));
                });
            }
            default -> {
            }
        }
    }

    private void toggleAndRefresh(Player player, MenuManager manager, String path, boolean current) {
        config.set(path, !current);
        manager.open(player, new DisplayMenu(config, chatInput));
    }
}
