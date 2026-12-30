package dev.sacdj.scde.menu;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.dummy.DummyManager;
import dev.sacdj.scde.util.ChatInputManager;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

public final class MainMenu implements MenuScreen {

    private final ScdeConfig config;
    private final ChatInputManager chatInput;

    public MainMenu(ScdeConfig config, ChatInputManager chatInput) {
        this.config = config;
        this.chatInput = chatInput;
    }

    @Override
    public Inventory build(Player player) {
        ScdeMenuHolder holder = new ScdeMenuHolder(this);
        Inventory inv = Bukkit.createInventory(holder, 27, "Combat Disabled Effects");
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, MenuItems.filler());
        }
        inv.setItem(9, MenuItems.nav(Material.IRON_SWORD, "Combat", "Duration, tagging rules, PvE mode, teams."));
        inv.setItem(10, MenuItems.nav(Material.POTION, "Disabled Effects", "Which effects get suppressed."));
        inv.setItem(11, MenuItems.nav(Material.SPYGLASS, "Proximity", "Tag by nearby range, no hit required."));
        inv.setItem(12, MenuItems.nav(Material.NOTE_BLOCK, "Sounds", "Combat/safe sound, pitch, volume."));
        inv.setItem(13, MenuItems.nav(Material.OAK_SIGN, "Display", "Actionbar and title toggles."));
        inv.setItem(14, MenuItems.nav(Material.ARMOR_STAND, "Dummies",
                "Per-dummy invincible/pinned toggles and removal.", "Needs SCDCC installed."));
        inv.setItem(22, MenuItems.nav(Material.WHITE_BANNER, "Teams",
                "Click for the team commands - any player can use these."));
        return inv;
    }

    @Override
    public void onClick(Player player, int slot, MenuManager manager) {
        MenuScreen next = switch (slot) {
            case 9 -> new CombatMenu(config, chatInput);
            case 10 -> new DisabledEffectsMenu(config, chatInput);
            case 11 -> new ProximityMenu(config, chatInput);
            case 12 -> new SoundsMenu(config, chatInput);
            case 13 -> new DisplayMenu(config, chatInput);
            case 14 -> new DummyListMenu(config, chatInput, Bukkit.getServicesManager().load(DummyManager.class));
            case 22 -> {
                showTeamCommands(player);
                yield null;
            }
            default -> null;
        };
        if (next != null) {
            manager.open(player, next);
        }
    }

    /** Teams are a per-player action, not a server config setting, so this
     * doesn't get its own toggle screen the way everything else here does -
     * just surfaces the /scde team command (which any player, not just
     * admins, can already use) as clickable buttons. */
    private void showTeamCommands(Player player) {
        player.closeInventory();
        player.sendMessage(ChatColor.GOLD + "Team commands:");
        sendSuggest(player, "/scde team request <player>", "Request a player join your team.");
        sendRun(player, "/scde team confirm", "Accept the most recent pending request sent to you.");
        sendRun(player, "/scde team reset", "Leave your current team.");
    }

    private void sendSuggest(Player player, String command, String hover) {
        TextComponent component = new TextComponent(new ComponentBuilder(command).color(ChatColor.AQUA).create());
        component.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command));
        component.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text(new ComponentBuilder(hover).color(ChatColor.GRAY).create())));
        player.spigot().sendMessage(component);
    }

    private void sendRun(Player player, String command, String hover) {
        TextComponent component = new TextComponent(new ComponentBuilder(command).color(ChatColor.AQUA).create());
        component.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        component.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text(new ComponentBuilder(hover).color(ChatColor.GRAY).create())));
        player.spigot().sendMessage(component);
    }
}
