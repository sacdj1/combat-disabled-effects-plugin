package dev.sacdj.scde;

import dev.sacdj.scde.combat.CombatListener;
import dev.sacdj.scde.combat.CombatManager;
import dev.sacdj.scde.command.ScdeCommand;
import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.effect.EffectGainListener;
import dev.sacdj.scde.effect.EffectManager;
import dev.sacdj.scde.proximity.ProximityManager;
import dev.sacdj.scde.team.TeamManager;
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

        getServer().getPluginManager().registerEvents(
                new CombatListener(config, combatManager, effectManager, teamManager), this);
        getServer().getPluginManager().registerEvents(new EffectGainListener(combatManager, config), this);
        getCommand("scde").setExecutor(new ScdeCommand(config, combatManager, teamManager));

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
