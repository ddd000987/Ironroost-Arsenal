package tw.sunlittown.turrets;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.platform.BukkitPlatform;

import java.util.random.RandomGenerator;

/** The plugin's entry point. All the work is in {@link TurretsCore}. */
public final class SunlitTurrets extends JavaPlugin {

    private TurretsCore core;

    @Override
    public void onEnable() {
        core = new TurretsCore(new BukkitPlatform(this), RandomGenerator.getDefault());
        core.start();
        getServer().getPluginManager().registerEvents(new TurretListener(core), this);
        getServer().getPluginManager().registerEvents(new tw.sunlittown.turrets.listener.RuleListener(core), this);
        getServer().getPluginManager().registerEvents(new tw.sunlittown.turrets.listener.CombatListener(core), this);
        TurretCommand command = new TurretCommand(core);
        PluginCommand c = getCommand("sunlitturrets");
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

    /** For other plugins and later features. */
    public TurretsCore core() {
        return core;
    }
}
