package dev.sacdj.scde.command;

import dev.sacdj.scde.combat.CombatManager;
import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.menu.MainMenu;
import dev.sacdj.scde.menu.MenuManager;
import dev.sacdj.scde.team.TeamManager;
import dev.sacdj.scde.util.ChatInputManager;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** {@code export}/{@code import}/{@code customitem}/{@code dummy}/
 * {@code settings} are still deferred until their underlying systems exist
 * (see the sibling item-disabling plugin's ScdiCommand for the pattern to
 * extend this with once they land). */
public final class ScdeCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("menu", "reload", "status", "team", "debug", "config");
    private static final List<String> DEBUG_SUBCOMMANDS = List.of("tag", "untag");
    private static final List<String> CONFIG_SUBCOMMANDS = List.of("get", "set", "list");
    private static final List<String> TEAM_SUBCOMMANDS = List.of("request", "confirm", "reset");

    private final ScdeConfig config;
    private final CombatManager combat;
    private final TeamManager teams;
    private final MenuManager menuManager;
    private final ChatInputManager chatInput;

    public ScdeCommand(ScdeConfig config, CombatManager combat, TeamManager teams,
                        MenuManager menuManager, ChatInputManager chatInput) {
        this.config = config;
        this.combat = combat;
        this.teams = teams;
        this.menuManager = menuManager;
        this.chatInput = chatInput;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player && player.hasPermission("scde.admin")) {
                menuManager.open(player, new MainMenu(config, chatInput));
            } else {
                sender.sendMessage(ChatColor.GRAY + "/scde status | team <request|confirm|reset>"
                        + (sender.hasPermission("scde.admin")
                        ? " | menu | reload | config <get|set|list> | debug <tag|untag>" : ""));
            }
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "menu" -> {
                if (!requireAdmin(sender)) {
                    break;
                }
                if (sender instanceof Player player) {
                    menuManager.open(player, new MainMenu(config, chatInput));
                } else {
                    sender.sendMessage(ChatColor.RED + "Only players can open the menu.");
                }
            }
            case "reload" -> {
                if (!requireAdmin(sender)) {
                    break;
                }
                config.reload();
                sender.sendMessage(ChatColor.GREEN + "Combat Disabled Effects config reloaded.");
            }
            case "status" -> handleStatus(sender);
            case "config" -> {
                if (!requireAdmin(sender)) {
                    break;
                }
                handleConfig(sender, Arrays.copyOfRange(args, 1, args.length));
            }
            case "team" -> handleTeam(sender, Arrays.copyOfRange(args, 1, args.length));
            case "debug" -> {
                if (!requireAdmin(sender)) {
                    break;
                }
                handleDebug(sender, Arrays.copyOfRange(args, 1, args.length));
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown subcommand.");
        }
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                 @NotNull String alias, String[] args) {
        if (args.length == 1) {
            return matches(SUBCOMMANDS, args[0]);
        }
        if (args[0].equalsIgnoreCase("config")) {
            if (args.length == 2) {
                return matches(CONFIG_SUBCOMMANDS, args[1]);
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("get") || args[1].equalsIgnoreCase("set"))) {
                return matches(configKeys(), args[2]);
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("set") && config.raw().contains(args[2])) {
                Object existing = config.raw().get(args[2]);
                if (existing instanceof Boolean) {
                    return matches(List.of("true", "false"), args[3]);
                }
                return matches(List.of(String.valueOf(existing)), args[3]);
            }
        }
        if (args[0].equalsIgnoreCase("team") && args.length == 2) {
            return matches(TEAM_SUBCOMMANDS, args[1]);
        }
        if (args[0].equalsIgnoreCase("debug")) {
            if (args.length == 2) {
                return matches(DEBUG_SUBCOMMANDS, args[1]);
            }
            if (args.length == 3) {
                List<String> names = new ArrayList<>();
                for (Player online : sender.getServer().getOnlinePlayers()) {
                    names.add(online.getName());
                }
                return matches(names, args[2]);
            }
        }
        return List.of();
    }

    private void handleStatus(CommandSender sender) {
        if (sender instanceof Player player) {
            boolean tagged = combat.isTagged(player);
            sender.sendMessage((tagged ? ChatColor.RED : ChatColor.GREEN)
                    + (tagged ? "You are currently tagged." : "You are not tagged."));
        } else {
            sender.sendMessage(ChatColor.GRAY + "" + combat.taggedPlayers().size() + " player(s) currently tagged.");
        }
    }

    private void handleConfig(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(ChatColor.GRAY + "/scde config <get|set|list> [key] [value]");
            return;
        }
        switch (args[0].toLowerCase()) {
            case "list" -> {
                for (String key : config.raw().getKeys(true)) {
                    if (config.raw().isConfigurationSection(key)) {
                        continue;
                    }
                    sender.sendMessage(ChatColor.AQUA + key + ChatColor.GRAY + " = " + ChatColor.YELLOW + config.raw().get(key));
                }
            }
            case "get" -> {
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "Usage: /scde config get <key>");
                    return;
                }
                if (!config.raw().contains(args[1])) {
                    sender.sendMessage(ChatColor.RED + "No such key: " + args[1]);
                    return;
                }
                sender.sendMessage(ChatColor.AQUA + args[1] + ChatColor.GRAY + " = " + ChatColor.YELLOW + config.raw().get(args[1]));
            }
            case "set" -> {
                if (args.length < 3) {
                    sender.sendMessage(ChatColor.RED + "Usage: /scde config set <key> <value>");
                    return;
                }
                if (!config.raw().contains(args[1])) {
                    sender.sendMessage(ChatColor.RED + "No such key: " + args[1] + " (use 'config list' to see valid keys).");
                    return;
                }
                Object parsed = parseValue(config.raw().get(args[1]), args[2]);
                config.set(args[1], parsed);
                sender.sendMessage(ChatColor.GREEN + args[1] + " set to " + parsed + ".");
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown config subcommand.");
        }
    }

    private void handleTeam(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "Only players can use teams.");
            return;
        }
        if (args.length == 0) {
            sender.sendMessage(ChatColor.GRAY + "/scde team <request|confirm|reset> [player]");
            return;
        }
        switch (args[0].toLowerCase()) {
            case "request" -> {
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "Usage: /scde team request <player>");
                    return;
                }
                Player target = player.getServer().getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(ChatColor.RED + "Player not found or offline.");
                    return;
                }
                String error = teams.request(player, target);
                if (error != null) {
                    sender.sendMessage(ChatColor.RED + error);
                    return;
                }
                player.sendMessage(ChatColor.GREEN + "Team request sent to " + target.getName() + ".");
                TextComponent accept = new TextComponent(
                        new ComponentBuilder("[Accept]").color(ChatColor.GREEN).bold(true).create());
                accept.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/scde team confirm"));
                accept.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new Text(new ComponentBuilder("Click to accept").color(ChatColor.GRAY).create())));
                target.sendMessage(ChatColor.GREEN + player.getName() + " wants to team up. ");
                target.spigot().sendMessage(accept);
            }
            case "confirm" -> {
                String error = teams.confirm(player);
                if (error != null) {
                    sender.sendMessage(ChatColor.RED + error);
                } else {
                    sender.sendMessage(ChatColor.GREEN + "You're now teamed up.");
                }
            }
            case "reset" -> {
                teams.reset(player);
                sender.sendMessage(ChatColor.GREEN + "You've left your team.");
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown team subcommand.");
        }
    }

    /** /scde debug tag|untag [player] - force a player into or out of
     * combat instantly, without needing a real hit to land. */
    private void handleDebug(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(ChatColor.GRAY + "/scde debug <tag|untag> [player]");
            return;
        }
        Player target;
        if (args.length >= 2) {
            target = sender.getServer().getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(ChatColor.RED + "Player not found or offline.");
                return;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            sender.sendMessage(ChatColor.RED + "Usage from console: /scde debug <tag|untag> <player>");
            return;
        }
        switch (args[0].toLowerCase()) {
            case "tag" -> {
                combat.tag(target);
                sender.sendMessage(ChatColor.GREEN + "Tagged " + target.getName() + ".");
            }
            case "untag" -> {
                combat.release(target);
                sender.sendMessage(ChatColor.GREEN + "Released " + target.getName() + ".");
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown debug subcommand.");
        }
    }

    private boolean requireAdmin(CommandSender sender) {
        if (sender.hasPermission("scde.admin")) {
            return true;
        }
        sender.sendMessage(ChatColor.RED + "You don't have permission to do that.");
        return false;
    }

    private Object parseValue(Object existing, String input) {
        if (existing instanceof Boolean) {
            return Boolean.parseBoolean(input);
        }
        if (existing instanceof Integer) {
            try {
                return Integer.parseInt(input);
            } catch (NumberFormatException e) {
                return existing;
            }
        }
        if (existing instanceof Long) {
            try {
                return Long.parseLong(input);
            } catch (NumberFormatException e) {
                return existing;
            }
        }
        if (existing instanceof Double) {
            try {
                return Double.parseDouble(input);
            } catch (NumberFormatException e) {
                return existing;
            }
        }
        return input;
    }

    private List<String> configKeys() {
        List<String> keys = new ArrayList<>();
        for (String key : config.raw().getKeys(true)) {
            if (!config.raw().isConfigurationSection(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    private List<String> matches(List<String> options, String prefix) {
        List<String> result = new ArrayList<>();
        StringUtil.copyPartialMatches(prefix, options, result);
        return result;
    }
}
