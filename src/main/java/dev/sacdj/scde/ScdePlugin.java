package dev.sacdj.scde;

import dev.sacdj.scde.combat.CombatListener;
import dev.sacdj.scde.combat.CombatManager;
import dev.sacdj.scde.command.ScdeCommand;
import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.effect.EffectGainListener;
import dev.sacdj.scde.effect.EffectManager;
import dev.sacdj.scde.menu.MenuManager;
import dev.sacdj.scde.proximity.ProximityManager;
import dev.sacdj.scde.team.TeamManager;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.plugin.java.JavaPlugin;

public final class ScdePlugin extends JavaPlugin {

    private ScdeConfig config;
    private EffectManager effectManager;
    private CombatManager combatManager;
    private ProximityManager proximityManager;
    private TeamManager teamManager;

    @Override
    public void onEnable() {
        config = new ScdeConfig(this);
        effectManager = new EffectManager(this, config);
        combatManager = new CombatManager(this, config, effectManager);
        teamManager = new TeamManager(this, config);
        proximityManager = new ProximityManager(this, config, combatManager, teamManager);
        MenuManager menuManager = new MenuManager(this);
        ChatInputManager chatInput = new ChatInputManager(this);

        getServer().getPluginManager().registerEvents(
                new CombatListener(config, combatManager, effectManager, teamManager), this);
        getServer().getPluginManager().registerEvents(new EffectGainListener(combatManager, config), this);
        getCommand("scde").setExecutor(new ScdeCommand(config, combatManager, teamManager, menuManager, chatInput));

        combatManager.start();
        proximityManager.start();
        teamManager.start();
        getLogger().info("Combat Disabled Effects enabled.");
    }

    @Override
    public void onDisable() {
        if (combatManager != null) {
            combatManager.stop();
        }
        if (proximityManager != null) {
            proximityManager.stop();
        }
        if (teamManager != null) {
            teamManager.stop();
        }
        getLogger().info("Combat Disabled Effects disabled.");
    }
}
