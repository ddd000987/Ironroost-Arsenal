package tw.sunlittown.ironroost;

import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.listener.TowerShots;
import tw.sunlittown.turrets.listener.RuleListener;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.menu.MenuHolder;
import tw.sunlittown.turrets.platform.BukkitPlatform;

import java.util.Arrays;
import java.util.List;
import java.util.random.RandomGenerator;

/** The plugin's only entry point. All the work is in {@link IronroostCore}. */
public final class IronroostPlugin extends JavaPlugin {

    private IronroostCore core;
    private final tw.sunlittown.ironroost.papi.PlaceholderRegistration placeholders =
            new tw.sunlittown.ironroost.papi.PlaceholderRegistration();

    @Override
    public void onEnable() {
        List<String> replaced = IronroostCore.replacedPluginsAmong(installedPluginNames(getServer().getPluginManager().getPlugins()));
        if (!replaced.isEmpty()) {
            getLogger().severe("Ironroost-Arsenal replaces " + String.join(" and ", replaced)
                    + ". Remove " + (replaced.size() == 1 ? "it" : "them") + " from the plugins folder and restart; Ironroost-Arsenal stays off until then.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        core = new IronroostCore(new BukkitPlatform(this), RandomGenerator.getDefault());
        try {
            core.start();
        } catch (IllegalStateException e) {
            getLogger().severe(e.getMessage());
            getLogger().severe("Ironroost-Arsenal stays off until this is fixed (nothing was changed). Fix it and restart the server.");
            core = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            SupporterBuild.notice(getResource(SupporterBuild.LICENSE_FILE)).ifPresent(getLogger()::info);
        } catch (java.io.IOException e) {
            getLogger().warning("Can't read " + SupporterBuild.LICENSE_FILE + ": " + e.getMessage());
        }
        var pm = getServer().getPluginManager();
        pm.registerEvents(new PlayerListener(core), this);
        pm.registerEvents(new DeathMessages(core), this);
        pm.registerEvents(new TurretListener(core.turrets()), this);
        pm.registerEvents(new RuleListener(core.turrets()), this);
        pm.registerEvents(new CombatListener(core.turrets()), this);
        TowerShots towerShots = new TowerShots(core.turrets());
        pm.registerEvents(towerShots, this);
        core.platform().repeat(towerShots::tick, 1);
        pm.registerEvents(new tw.sunlittown.ironroost.drone.DroneListener(core.drones(), this,
                p -> core.guns().hands().typeInHand(p) != null), this);
        pm.registerEvents(new tw.sunlittown.ironroost.drone.PilotListener(core.drones()), this);
        pm.registerEvents(core.drones().guard(), this);
        pm.registerEvents(core.drones().grudges(), this);
        pm.registerEvents(new tw.sunlittown.ironroost.drone.LooseDroneListener(core.drones().loose()), this);
        pm.registerEvents(new tw.sunlittown.ironroost.gun.GunListener(core.guns()), this);
        pm.registerEvents(core.guns().daze(), this);
        pm.registerEvents(new tw.sunlittown.ironroost.gun.GunHitFeedbackListener(core.gunHitFeedback()), this);
        registerCompanionChannel();
        pm.registerEvents(new tw.sunlittown.turrets.listener.AmmoBoxListener(this), this);
        pm.registerEvents(new tw.sunlittown.turrets.listener.AmmoBagListener(core.platform(), core.turrets().ammo().bags()), this);
        if (core.platform() instanceof BukkitPlatform bp) {
            pm.registerEvents(bp.inventoryArtListener(), this);
            pm.registerEvents(new tw.sunlittown.turrets.listener.DamageMonitor(bp.damageWatch()), this);
            pm.registerEvents(new tw.sunlittown.turrets.listener.SteadyHitListener(bp::heldSteady), this);
            pm.registerEvents(new tw.sunlittown.turrets.listener.TurretEntityListener(bp::entityAddedToWorld), this);
        }
        IronroostCommand command = new IronroostCommand(core, new TurretCommand(core.turrets()),
                new tw.sunlittown.ironroost.drone.DroneCommand(core.drones()));
        PluginCommand c = getCommand("arsenal");
        if (c != null) {
            c.setExecutor(command);
            c.setTabCompleter(command);
        }
        PluginCommand drone = getCommand("drone");
        if (drone != null) {
            TabExecutor shortcut = command.shortcut("drone");
            drone.setExecutor(shortcut);
            drone.setTabCompleter(shortcut);
        }
        registerAliases(command);
        IronroostApiImpl api = new IronroostApiImpl(core);
        getServer().getServicesManager().register(tw.sunlittown.ironroost.api.IronroostApi.class, api, this,
                org.bukkit.plugin.ServicePriority.Normal);
        if (pm.isPluginEnabled("PlaceholderAPI")) {
            registerPlaceholders();
        }
        // economy plugins may give Vault their economy only after every plugin is on
        getServer().getScheduler().runTaskLater(this, () -> {
            if (core != null) {
                core.turrets().purse().serverStarted();
            }
        }, 100);
        // plugins that add drone weapons or protection do it in their own onEnable, after ours: read the files again once
        // all are on
        getServer().getScheduler().runTask(this, () -> {
            if (core != null && (api.addedWeapons() > 0 || !core.turrets().protectionAddons().isEmpty())) {
                core.turrets().reload().forEach(getLogger()::warning);
            }
        });
    }

    /** In its own method so PlaceholderAPI's classes are only loaded when it is installed. */
    private void registerPlaceholders() {
        try {
            var expansion = new tw.sunlittown.ironroost.papi.IronroostExpansion(new tw.sunlittown.ironroost.papi.PlaceholderValues(core),
                    getPluginMeta().getVersion());
            boolean ok = placeholders.add(expansion::register, expansion::unregister);
            getLogger().info(ok ? "PlaceholderAPI found: %ironroostarsenal_...% placeholders are on" : "PlaceholderAPI refused Ironroost-Arsenal's placeholders");
        } catch (LinkageError | RuntimeException e) {
            getLogger().warning("Could not add the PlaceholderAPI placeholders (" + e + "); everything else works");
        }
    }

    /** config.yml command-aliases: /st, /bd … as shortcuts, only where no other plugin uses the name. */
    private void registerAliases(IronroostCommand root) {
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                new java.io.File(getDataFolder(), "config.yml"));
        org.bukkit.command.CommandMap map = getServer().getCommandMap();
        List<String> warnings = new java.util.ArrayList<>();
        // names other plugins declare count as taken even when those plugins are enabled after us
        @SuppressWarnings("deprecation")
        java.util.Set<String> declared = tw.sunlittown.ironroost.command.CommandAliases.declaredByOthers(
                java.util.Arrays.stream(getServer().getPluginManager().getPlugins()).map(org.bukkit.plugin.Plugin::getDescription).toList(),
                getName());
        var plan = tw.sunlittown.ironroost.command.CommandAliases.plan(config.getConfigurationSection("command-aliases"),
                name -> map.getCommand(name) != null || declared.contains(name), warnings);
        warnings.forEach(getLogger()::warning);
        plan.forEach((alias, sub) -> {
            TabExecutor shortcut = root.shortcut(sub);
            map.register("ironroost-arsenal", new org.bukkit.command.Command(alias, "Shortcut for /ars " + sub,
                    "/" + alias + " help", List.of()) {
                @Override
                public boolean execute(org.bukkit.command.CommandSender sender, String label, String[] args) {
                    return shortcut.onCommand(sender, this, label, args);
                }

                @Override
                public List<String> tabComplete(org.bukkit.command.CommandSender sender, String alias, String[] args) {
                    List<String> out = shortcut.onTabComplete(sender, this, alias, args);
                    return out == null ? List.of() : out;
                }
            });
        });
        if (!plan.isEmpty()) {
            getLogger().info("Command shortcuts: /" + String.join(", /", plan.keySet()));
        }
    }

    private void registerCompanionChannel() {
        var messenger = getServer().getMessenger();
        String channel = tw.sunlittown.ironroost.companion.CompanionProtocol.CHANNEL;
        messenger.registerOutgoingPluginChannel(this, channel);
        messenger.registerIncomingPluginChannel(this, channel, (ch, player, message) -> {
            if (core != null) {
                core.companion().onMessage(player, message);
            }
        });
        core.companion().transport((player, payload) -> {
            if (player != null && player.isOnline()) {
                player.sendPluginMessage(this, channel, payload);
            }
        });
    }

    @Override
    public void onDisable() {
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
        closeMenus(); // nothing protects an open menu once the plugin is off, and its icons look like real items
        getServer().getServicesManager().unregisterAll(this);
        // it stays registered across /papi reload (persist), so it would answer for a plugin that is off
        placeholders.remove(getLogger());
        if (core != null) {
            core.stop();
        }
    }

    private void closeMenus() {
        for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof MenuHolder) {
                p.closeInventory();
            }
        }
    }

    /**
     * The names of every plugin the server loaded, enabled or not. A plugin Ironroost-Arsenal replaces may be loaded
     * after Ironroost-Arsenal and so not be enabled yet when this runs; checking only enabled plugins would miss it.
     */
    static List<String> installedPluginNames(Plugin[] plugins) {
        return Arrays.stream(plugins).map(Plugin::getName).toList();
    }

    /** For other plugins until the public API exists. */
    public IronroostCore core() {
        return core;
    }
}
