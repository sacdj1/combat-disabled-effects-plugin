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
        inv.setItem(13, MenuItems.toggle("Spread cancel particles", config.effectParticleSpread(),
                "Multiple frozen effects at once get their own angular", "sector instead of stacking on the same spot."));
        inv.setItem(14, MenuItems.toggle("Swirl particle style", config.effectParticleSwirlStyle(),
                "On: several small glyphs around the whole body.", "Off: one glyph above the head."));
        inv.setItem(15, MenuItems.toggle("Particles follow player", config.effectParticleFollowPlayer(),
                "Cancel-display glyphs track the player's movement", "instead of staying put where they spawned."));
        inv.setItem(16, MenuItems.toggle("Hide own particles", config.hideOwnEffectParticles(),
                "Hides your OWN cancel-display glyphs from your own", "client only - others still see them normally."));
        inv.setItem(17, MenuItems.editable(Material.ENDER_PEARL, "Particle radius",
                String.valueOf(config.effectParticleRadius()),
                "How far (blocks) from the player the glyphs spawn."));
        inv.setItem(18, MenuItems.editable(Material.ENDER_PEARL, "Particle scale",
                String.valueOf(config.effectParticleScale()),
                "Uniform size multiplier for the glyphs."));
        inv.setItem(19, MenuItems.editable(Material.CLOCK, "Particle interval (ticks)",
                String.valueOf(config.effectParticleIntervalTicks()),
                "How often a fresh burst spawns for each frozen effect."));
        inv.setItem(20, MenuItems.editable(Material.CLOCK, "Particle lifetime (ticks)",
                String.valueOf(config.effectParticleLifetimeTicks()),
                "How long each glyph instance lives before disappearing."));
        inv.setItem(21, MenuItems.toggle("Tag flash uses symbol", config.tagFlashUseSymbol(),
                "Off: the fresh-tag actionbar flash prefixes \"(Tagged!) \".",
                "On: uses the symbol below instead - much more compact",
                "in a combined actionbar with other SCDI-family products."));
        inv.setItem(22, MenuItems.editable(Material.NAME_TAG, "Tag flash symbol",
                config.tagFlashSymbol()));
        inv.setItem(23, MenuItems.toggle("Timer under nametag", config.showTimerAboveHead(),
                "A second countdown display via the below_name scoreboard",
                "slot - independent of the floating text display above.",
                "This slot is server-wide/shared - only enable in ONE",
                "SCDI-family product at a time."));
        inv.setItem(24, MenuItems.editable(Material.CLOCK, "Tag flash speed (ticks)",
                String.valueOf(config.tagFlashIntervalTicks()),
                "Ticks between each flash frame - lower is faster.", "1 = every tick, the fastest possible flash."));
        inv.setItem(25, MenuItems.toggle("Floating timer display", config.showTimerTextDisplay(),
                "Real in-world countdown that follows above a tagged", "player's head - independent of the below-name toggle."));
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
            case 13 -> toggleAndRefresh(player, manager, "display.effect-particle-spread", config.effectParticleSpread());
            case 14 -> toggleAndRefresh(player, manager, "display.effect-particle-swirl-style", config.effectParticleSwirlStyle());
            case 15 -> toggleAndRefresh(player, manager, "display.effect-particle-follow-player", config.effectParticleFollowPlayer());
            case 16 -> toggleAndRefresh(player, manager, "display.effect-particle-hide-own", config.hideOwnEffectParticles());
            case 17 -> editDouble(player, manager, "display.effect-particle-radius", "particle radius");
            case 18 -> editDouble(player, manager, "display.effect-particle-scale", "particle scale");
            case 19 -> editLong(player, manager, "display.effect-particle-interval-ticks", "particle interval (ticks)");
            case 20 -> editLong(player, manager, "display.effect-particle-lifetime-ticks", "particle lifetime (ticks)");
            case 21 -> toggleAndRefresh(player, manager, "display.tag-flash-use-symbol", config.tagFlashUseSymbol());
            case 22 -> {
                player.closeInventory();
                player.sendMessage(ChatColor.YELLOW + "Type the new tag flash symbol:");
                chatInput.awaitInput(player, input -> {
                    config.set("display.tag-flash-symbol", input.trim());
                    player.sendMessage(ChatColor.GREEN + "Updated.");
                    manager.open(player, new DisplayMenu(config, chatInput));
                });
            }
            case 23 -> toggleAndRefresh(player, manager, "display.show-timer-above-head", config.showTimerAboveHead());
            case 24 -> editLong(player, manager, "combat.tag-flash-interval-ticks", "tag flash speed (ticks)");
            case 25 -> toggleAndRefresh(player, manager, "display.show-timer-text-display", config.showTimerTextDisplay());
            default -> {
            }
        }
    }

    private void toggleAndRefresh(Player player, MenuManager manager, String path, boolean current) {
        config.set(path, !current);
        manager.open(player, new DisplayMenu(config, chatInput));
    }

    private void editDouble(Player player, MenuManager manager, String path, String label) {
        player.closeInventory();
        player.sendMessage(ChatColor.YELLOW + "Type the new " + label + ":");
        chatInput.awaitInput(player, input -> {
            try {
                config.set(path, Double.parseDouble(input.trim()));
                player.sendMessage(ChatColor.GREEN + "Updated.");
            } catch (NumberFormatException e) {
                player.sendMessage(ChatColor.RED + "Not a number - unchanged.");
            }
            manager.open(player, new DisplayMenu(config, chatInput));
        });
    }

    private void editLong(Player player, MenuManager manager, String path, String label) {
        player.closeInventory();
        player.sendMessage(ChatColor.YELLOW + "Type the new " + label + ":");
        chatInput.awaitInput(player, input -> {
            try {
                config.set(path, Long.parseLong(input.trim()));
                player.sendMessage(ChatColor.GREEN + "Updated.");
            } catch (NumberFormatException e) {
                player.sendMessage(ChatColor.RED + "Not a number - unchanged.");
            }
            manager.open(player, new DisplayMenu(config, chatInput));
        });
    }
}
