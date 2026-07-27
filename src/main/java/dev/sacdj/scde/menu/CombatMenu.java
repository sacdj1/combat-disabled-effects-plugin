package dev.sacdj.scde.menu;

import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

public final class CombatMenu implements MenuScreen {

    private final ScdeConfig config;
    private final ChatInputManager chatInput;

    public CombatMenu(ScdeConfig config, ChatInputManager chatInput) {
        this.config = config;
        this.chatInput = chatInput;
    }

    @Override
    public Inventory build(Player player) {
        ScdeMenuHolder holder = new ScdeMenuHolder(this);
        Inventory inv = Bukkit.createInventory(holder, 36, "Combat Settings");
        for (int i = 0; i < 36; i++) {
            inv.setItem(i, MenuItems.filler());
        }
        inv.setItem(0, MenuItems.nav(Material.ARROW, "<- Back"));
        inv.setItem(9, MenuItems.editable(Material.CLOCK, "Duration (ms)",
                String.valueOf(config.raw().getLong("combat.duration-ms"))));
        inv.setItem(10, MenuItems.toggle("Tag attacker", config.tagAttacker(),
                "Attacker also gets locked, not just the victim."));
        inv.setItem(11, MenuItems.toggle("Tag victim", config.tagVictim()));
        inv.setItem(12, MenuItems.toggle("PvE mode", config.pveMode(),
                "Also lock on mob damage in either direction."));
        inv.setItem(13, MenuItems.toggle("Retag resets timer", config.retagResetsTimer()));
        inv.setItem(14, MenuItems.toggle("Show retag flash", config.showRetagFlash(),
                "Brief actionbar flash when a hit retags, same as a fresh tag."));
        inv.setItem(15, MenuItems.toggle("Reset on death", config.resetOnDeath()));
        inv.setItem(16, MenuItems.toggle("Ignore creative", config.ignoreCreative()));
        inv.setItem(18, MenuItems.toggle("Ranged attacks tag", config.rangedAttacksTag()));
        inv.setItem(19, MenuItems.toggle("Snowballs tag", config.snowballsTag(),
                "Off by default - snowballs deal 0 damage to players."));
        inv.setItem(20, MenuItems.toggle("Hit tagging enabled", config.hitTaggingEnabled(),
                "Master switch for all hit-based tagging."));
        inv.setItem(21, MenuItems.toggle("Team tag attacker", config.teamTagAttacker(),
                "Hitting a teammate still tags you."));
        inv.setItem(22, MenuItems.toggle("Team tag victim", config.teamTagVictim(),
                "Being hit by a teammate tags you."));
        inv.setItem(24, MenuItems.toggle("Passive restore", config.passiveRestore(),
                "Safety net: periodically re-verify untagged players have nothing left frozen."));
        inv.setItem(25, MenuItems.editable(Material.CLOCK, "Passive restore interval (ticks)",
                String.valueOf(config.passiveRestoreIntervalTicks())));
        return inv;
    }

    @Override
    public void onClick(Player player, int slot, MenuManager manager) {
        switch (slot) {
            case 0 -> manager.open(player, new MainMenu(config, chatInput));
            case 9 -> {
                player.closeInventory();
                player.sendMessage(ChatColor.YELLOW + "Type the new combat duration in milliseconds:");
                chatInput.awaitInput(player, input -> {
                    try {
                        long ms = Long.parseLong(input.trim());
                        config.set("combat.duration-ms", ms);
                        player.sendMessage(ChatColor.GREEN + "Combat duration set to " + ms + "ms.");
                    } catch (NumberFormatException e) {
                        player.sendMessage(ChatColor.RED + "Not a number - unchanged.");
                    }
                    manager.open(player, new CombatMenu(config, chatInput));
                });
            }
            case 10 -> toggleAndRefresh(player, manager, "combat.tag-attacker", config.tagAttacker());
            case 11 -> toggleAndRefresh(player, manager, "combat.tag-victim", config.tagVictim());
            case 12 -> toggleAndRefresh(player, manager, "combat.pve-mode", config.pveMode());
            case 13 -> toggleAndRefresh(player, manager, "combat.retag-resets-timer", config.retagResetsTimer());
            case 14 -> toggleAndRefresh(player, manager, "combat.show-retag-flash", config.showRetagFlash());
            case 15 -> toggleAndRefresh(player, manager, "combat.reset-on-death", config.resetOnDeath());
            case 16 -> toggleAndRefresh(player, manager, "combat.ignore-creative", config.ignoreCreative());
            case 18 -> toggleAndRefresh(player, manager, "combat.ranged-attacks-tag", config.rangedAttacksTag());
            case 19 -> toggleAndRefresh(player, manager, "combat.snowballs-tag", config.snowballsTag());
            case 20 -> toggleAndRefresh(player, manager, "combat.hit-tagging-enabled", config.hitTaggingEnabled());
            case 21 -> toggleAndRefresh(player, manager, "combat.team-tag-attacker", config.teamTagAttacker());
            case 22 -> toggleAndRefresh(player, manager, "combat.team-tag-victim", config.teamTagVictim());
            case 24 -> toggleAndRefresh(player, manager, "combat.passive-restore", config.passiveRestore());
            case 25 -> {
                player.closeInventory();
                player.sendMessage(ChatColor.YELLOW + "Type the new passive restore interval in ticks:");
                chatInput.awaitInput(player, input -> {
                    try {
                        config.set("combat.passive-restore-interval-ticks", Long.parseLong(input.trim()));
                    } catch (NumberFormatException e) {
                        player.sendMessage(ChatColor.RED + "Not a number - unchanged.");
                    }
                    manager.open(player, new CombatMenu(config, chatInput));
                });
            }
            default -> {
            }
        }
    }

    private void toggleAndRefresh(Player player, MenuManager manager, String path, boolean current) {
        config.set(path, !current);
        manager.open(player, new CombatMenu(config, chatInput));
    }
}
