package dev.sacdj.scde;

import dev.sacdj.scde.combat.CombatListener;
import dev.sacdj.scde.combat.CombatManager;
import dev.sacdj.scde.combat.OneShotTracker;
import dev.sacdj.scde.combat.SpawnKillProtectionTracker;
import dev.sacdj.scde.command.ScdeCommand;
import dev.sacdj.scde.config.ScdeConfig;
import dev.sacdj.scde.dummy.DummyListener;
import dev.sacdj.scde.dummy.DummyManager;
import dev.sacdj.scde.effect.EffectGainListener;
import dev.sacdj.scde.effect.EffectManager;
import dev.sacdj.scde.menu.MenuManager;
import dev.sacdj.scde.proximity.ProximityManager;
import dev.sacdj.scde.team.TeamManager;
import dev.sacdj.scde.util.ChatInputManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class ScdePlugin extends JavaPlugin {

    private ScdeConfig config;
    private EffectManager effectManager;
    private CombatManager combatManager;
    private ProximityManager proximityManager;
    private TeamManager teamManager;
    private MenuManager menuManager;

    @Override
    public void onEnable() {
        config = new ScdeConfig(this);
        effectManager = new EffectManager(this, config);
        OneShotTracker oneShotTracker = new OneShotTracker(config);
        SpawnKillProtectionTracker spawnKillProtection = new SpawnKillProtectionTracker(config);
        combatManager = new CombatManager(this, config, effectManager, oneShotTracker);
        teamManager = new TeamManager(this, config);
        proximityManager = new ProximityManager(this, config, combatManager, teamManager);
        DummyManager dummyManager = new DummyManager();
        // registered as a plain internal service (not a cross-plugin
        // Family* API) purely so DummyListMenu/DummyDetailMenu - which
        // live several "back button" hops away from here - can look it up
        // without threading a new constructor parameter through every
        // leaf menu screen.
        getServer().getServicesManager().register(DummyManager.class, dummyManager, this, ServicePriority.Normal);
        menuManager = new MenuManager(this);
        ChatInputManager chatInput = new ChatInputManager(this);

        getServer().getPluginManager().registerEvents(
                new CombatListener(config, combatManager, effectManager, teamManager, oneShotTracker, spawnKillProtection), this);
        getServer().getPluginManager().registerEvents(new EffectGainListener(combatManager, effectManager, config), this);
        getServer().getPluginManager().registerEvents(new DummyListener(dummyManager, combatManager, config), this);
        getCommand("scde").setExecutor(new ScdeCommand(config, combatManager, teamManager, dummyManager, menuManager, chatInput));

        combatManager.start();
        proximityManager.start();
        teamManager.start();
        menuManager.start();
        getLogger().info("Combat Disabled Effects enabled.");
    }

    @Override
    public void onDisable() {
        getServer().getServicesManager().unregisterAll(this);
        if (combatManager != null) {
            combatManager.stop();
        }
        if (proximityManager != null) {
            proximityManager.stop();
        }
        if (teamManager != null) {
            teamManager.stop();
        }
        if (menuManager != null) {
            menuManager.stop();
        }
        getLogger().info("Combat Disabled Effects disabled.");
    }
}
