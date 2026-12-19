package tw.sunlittown.ironroost;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.listener.RuleListener;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.platform.BukkitPlatform;

import java.util.Arrays;
import java.util.List;
import java.util.random.RandomGenerator;

/** The plugin's only entry point. All the work is in {@link IronroostCore}. */
public final class IronroostPlugin extends JavaPlugin {

    private IronroostCore core;

    @Override
    public void onEnable() {
        List<String> replaced = IronroostCore.replacedPluginsAmong(installedPluginNames(getServer().getPluginManager().getPlugins()));
        if (!replaced.isEmpty()) {
            getLogger().severe("Ironroost replaces " + String.join(" and ", replaced)
                    + ". Remove " + (replaced.size() == 1 ? "it" : "them") + " from the plugins folder and restart; Ironroost stays off until then.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        core = new IronroostCore(new BukkitPlatform(this), RandomGenerator.getDefault());
        try {
            core.start();
        } catch (IllegalStateException e) {
            getLogger().severe(e.getMessage());
            getLogger().severe("Ironroost stays off until this is fixed (nothing was changed). Fix it and restart the server.");
            core = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        var pm = getServer().getPluginManager();
        pm.registerEvents(new PlayerListener(core), this);
        pm.registerEvents(new TurretListener(core.turrets()), this);
        pm.registerEvents(new RuleListener(core.turrets()), this);
        pm.registerEvents(new CombatListener(core.turrets()), this);
        pm.registerEvents(new tw.sunlittown.ironroost.drone.DroneListener(core.drones(), this), this);
        if (core.platform() instanceof BukkitPlatform bp) {
            pm.registerEvents(new tw.sunlittown.turrets.listener.DamageMonitor(bp.damageWatch()), this);
        }
        IronroostCommand command = new IronroostCommand(core, new TurretCommand(core.turrets()),
                new tw.sunlittown.ironroost.drone.DroneCommand(core.drones()));
        PluginCommand c = getCommand("ironroost");
        if (c != null) {
            c.setExecutor(command);
            c.setTabCompleter(command);
        }
    }

    @Override
    public void onDisable() {
        if (core != null) {
            core.stop();
        }
    }

    /**
     * The names of every plugin the server loaded, enabled or not. A plugin Ironroost replaces may be loaded
     * after Ironroost and so not be enabled yet when this runs; checking only enabled plugins would miss it.
     */
    static List<String> installedPluginNames(Plugin[] plugins) {
        return Arrays.stream(plugins).map(Plugin::getName).toList();
    }

    /** For other plugins until the public API exists. */
    public IronroostCore core() {
        return core;
    }
}
