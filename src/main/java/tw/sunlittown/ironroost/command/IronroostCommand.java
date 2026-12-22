package tw.sunlittown.ironroost.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabExecutor;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.store.Database;
import tw.sunlittown.ironroost.store.StorageException;
import tw.sunlittown.ironroost.store.StorageMigrator;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.StorageSettings;
import tw.sunlittown.ironroost.store.StorageType;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.Platform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * /ironroost (alias /ir): the one command. {@code /ir turret ...} runs the turret commands, {@code /ir reload}
 * reloads everything, {@code /ir status} shows the version, storage and other servers, {@code /ir migrate-storage}
 * copies the data from SQLite to MySQL, and {@code /ir help} lists what the sender may use. Drone commands join in
 * a later milestone.
 */
public final class IronroostCommand implements TabExecutor {

    public static final List<String> SUBCOMMANDS = List.of("help", "menu", "turret", "drone", "gun", "shop", "ammo", "reload", "status",
            "migrate-storage");
    static final String RELOAD_PERMISSION = "ironroost.turret.command.reload";
    static final String STATUS_PERMISSION = "ironroost.command.status";
    /** The optional plugins /ir status reports. */
    public static final List<String> OPTIONAL_PLUGINS = List.of("Vault", "WorldGuard", "Towny", "Lands", "GriefPrevention", "PlaceholderAPI");
    /** Plugins that fight Ironroost's guns for the same keys (plan 7.4): /ir status warns when one is installed. */
    public static final List<String> CLASHING_GUN_PLUGINS = List.of("WeaponMechanics");

    private final IronroostCore core;
    private final TurretCommand turret;
    private final tw.sunlittown.ironroost.drone.DroneCommand drone;
    private final tw.sunlittown.ironroost.gun.GunCommand gun;

    /** Opens the database /ir migrate-storage copies into. */
    @FunctionalInterface
    public interface TargetOpener {
        Database open(StorageSettings settings, java.nio.file.Path dataFolder) throws StorageException;
    }

    private TargetOpener targetOpener = Database::open;
    private long migrateFlushMillis = 10_000;
    /** True while /ir migrate-storage is copying: a second copy into the same empty database would collide. */
    private final AtomicBoolean migrating = new AtomicBoolean();

    public IronroostCommand(IronroostCore core, TurretCommand turret) {
        this(core, turret, new tw.sunlittown.ironroost.drone.DroneCommand(core.drones()));
    }

    public IronroostCommand(IronroostCore core, TurretCommand turret, tw.sunlittown.ironroost.drone.DroneCommand drone) {
        this.drone = drone;
        this.gun = new tw.sunlittown.ironroost.gun.GunCommand(core.guns());
        this.core = core;
        this.turret = turret;
    }

    /** For tests: another database to copy into, and how long to wait for unsaved changes. */
    public void migrationForTests(TargetOpener opener, long flushMillis) {
        this.targetOpener = opener;
        this.migrateFlushMillis = flushMillis;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? (sender instanceof org.bukkit.entity.Player ? "menu" : "help") : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> help(sender, label);
            case "menu" -> {
                if (sender instanceof org.bukkit.entity.Player p) {
                    core.drones().menus().openHome(p);
                } else {
                    help(sender, label);
                }
            }
            case "shop" -> drone.onCommand(sender, command, label + " drone", new String[] {"shop"});
            case "ammo" -> ammo(sender, label);
            case "turret", "turrets" -> turret.onCommand(sender, command, label + " turret", rest(args));
            case "drone", "drones" -> drone.onCommand(sender, command, label + " drone", rest(args));
            case "gun", "guns" -> gun.onCommand(sender, command, label + " gun", rest(args));
            case "reload" -> turret.onCommand(sender, command, label + " turret", new String[] {"reload"});
            case "status" -> status(sender);
            case "migrate-storage" -> migrate(sender, label, rest(args));
            default -> lang().send(sender, "command.unknown", "label", label);
        }
        return true;
    }

    private Lang lang() {
        return core.turrets().lang();
    }

    /** /ir ammo: the ammo kinds (their item and rounds per item), and for admins how to give them. */
    private void ammo(CommandSender s, String label) {
        Lang l = lang();
        var catalog = core.turrets().ammo().catalog();
        l.send(s, "root-ammo.header");
        for (var a : catalog.items().values()) {
            s.sendMessage(l.get("root-ammo.line", "id", a.id(), "item", core.turrets().ammo().name(a, l), "material", a.material(),
                    "rounds", a.rounds()));
        }
        if (s.hasPermission("ironroost.turret.command.giveammo")) {
            s.sendMessage(l.get("root-ammo.give", "label", label));
        }
        if (s.hasPermission(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO)) {
            s.sendMessage(l.get("gun.help.ammo", "label", label + " gun"));
        }
    }

    /**
     * True if the menu, the shop and the drone commands are for this sender: help and tab completion show them by
     * the same rule.
     */
    static boolean droneVisible(CommandSender s) {
        return s.hasPermission(tw.sunlittown.ironroost.drone.DronesCore.PERM_USE)
                || s.hasPermission(tw.sunlittown.ironroost.drone.DroneCommand.PERM_UNLOCK);
    }

    private void help(CommandSender s, String label) {
        var lang = lang();
        lang.send(s, "root-help.header");
        boolean drones = droneVisible(s);
        s.sendMessage(lang.get("root-help.help", "label", label));
        if (drones) {
            s.sendMessage(lang.get("root-help.menu", "label", label));
            s.sendMessage(lang.get("root-help.shop", "label", label));
        }
        s.sendMessage(lang.get("root-help.ammo", "label", label));
        s.sendMessage(lang.get("root-help.turret", "label", label));
        if (drones) {
            s.sendMessage(lang.get("root-help.drone", "label", label));
        }
        if (tw.sunlittown.ironroost.gun.GunCommand.anyAllowed(s)) {
            s.sendMessage(lang.get("root-help.gun", "label", label));
        }
        if (s.hasPermission(RELOAD_PERMISSION)) {
            s.sendMessage(lang.get("root-help.reload", "label", label));
        }
        if (s.hasPermission(STATUS_PERMISSION)) {
            s.sendMessage(lang.get("root-help.status", "label", label));
        }
        if (s instanceof ConsoleCommandSender) {
            s.sendMessage(lang.get("root-help.migrate", "label", label));
        }
    }

    private void status(CommandSender s) {
        if (!s.hasPermission(STATUS_PERMISSION)) {
            lang().send(s, "command.no-permission");
            return;
        }
        Lang l = lang();
        Platform platform = core.platform();
        s.sendMessage(l.get("status.header", "version", platform.pluginVersion()));
        StorageService storage = core.turrets().storage();
        if (storage != null) {
            StorageService.Status st = storage.status();
            s.sendMessage(l.get("status.storage", "where", st.where()));
            s.sendMessage(l.get("status.server", "server", st.serverId(),
                    "mode", l.get(st.shared() ? "status.mode-shared" : "status.mode-standalone")));
            s.sendMessage(st.connected() ? l.get("status.database-ok")
                    : l.get("status.database-down", "error", st.lastError() == null ? "?" : st.lastError()));
            s.sendMessage(l.get("status.writes", "count", st.pendingWrites()));
            if (st.shared()) {
                s.sendMessage(l.get("status.leases", "held", st.leasesHeld(), "waiting", st.playersWaiting()));
                s.sendMessage(l.get("status.servers", "count", st.otherServers()));
                s.sendMessage(st.configMismatches().isEmpty() ? l.get("status.config-same")
                        : l.get("status.config-different", "servers", String.join("; ", st.configMismatches())));
            }
        }
        s.sendMessage(l.get("status.turrets", "here", core.turrets().turrets().size()));
        s.sendMessage(l.get("status.drones", "out", core.drones().activeCount(),
                "state", l.get(core.drones().settings().enabled() ? "status.drones-on" : "status.drones-off")));
        net.kyori.adventure.text.Component plugins = net.kyori.adventure.text.Component.empty();
        boolean first = true;
        for (String name : OPTIONAL_PLUGINS) {
            if (!first) {
                plugins = plugins.append(net.kyori.adventure.text.Component.text(", ", net.kyori.adventure.text.format.NamedTextColor.GRAY));
            }
            first = false;
            plugins = plugins.append(l.get(platform.hasPlugin(name) ? "status.plugin-found" : "status.plugin-missing", "name", name));
        }
        s.sendMessage(l.get("status.guns", "count", core.guns().registry().types().size(),
                "state", l.get(core.guns().settings().enabled() ? "status.guns-on" : "status.guns-off")));
        java.util.List<String> moneyGuns = core.guns().reloading().moneyGunsWithoutEconomy();
        if (!moneyGuns.isEmpty()) {
            s.sendMessage(l.get("status.guns-money", "guns", String.join(", ", moneyGuns)));
        }
        var scoping = core.guns().scoping();
        s.sendMessage(l.get("status.guns-zoom", "method", l.get("status.zoom-method." + scoping.method().key())));
        java.util.List<String> capped = scoping.cappedGuns();
        if (!capped.isEmpty()) {
            s.sendMessage(l.get("status.guns-zoom-capped", "guns", String.join(", ", capped)));
        }
        s.sendMessage(l.get("status.plugins", "plugins", plugins));
        for (String clash : CLASHING_GUN_PLUGINS) {
            if (platform.hasPlugin(clash)) {
                s.sendMessage(l.get("status.gun-plugin-clash", "name", clash));
            }
        }
        java.util.List<String> missing = core.turrets().protection().missingRequired();
        if (!missing.isEmpty()) {
            s.sendMessage(l.get("status.protection-required", "plugins", String.join(", ", missing)));
        }
    }

    /** /ir migrate-storage sqlite mysql &lt;server-id&gt;: copies everything from this server's SQLite file to MySQL. */
    private void migrate(CommandSender s, String label, String[] args) {
        Lang l = lang();
        if (!(s instanceof ConsoleCommandSender)) {
            l.send(s, "migrate.console-only");
            return;
        }
        if (args.length != 3 || StorageType.parse(args[0]) != StorageType.SQLITE || StorageType.parse(args[1]) != StorageType.MYSQL) {
            l.send(s, "migrate.usage", "label", label);
            return;
        }
        String serverId = args[2];
        if (!serverId.matches("[A-Za-z0-9_.-]{1,64}") || serverId.equalsIgnoreCase(StorageSettings.STANDALONE)) {
            l.send(s, "migrate.bad-server-id", "server", serverId);
            return;
        }
        StorageService storage = core.turrets().storage();
        StorageSettings settings = core.turrets().storageSettings();
        if (storage == null || settings == null) {
            l.send(s, "migrate.failed", "error", "the storage is not running");
            return;
        }
        if (settings.type() != StorageType.SQLITE) {
            l.send(s, "migrate.not-sqlite", "type", settings.type().key());
            return;
        }
        Platform platform = core.platform();
        if (!platform.onlinePlayers().isEmpty()) {
            l.send(s, "migrate.players-online");
            return;
        }
        if (!migrating.compareAndSet(false, true)) {
            l.send(s, "migrate.running");
            return;
        }
        core.turrets().requestSave();
        long joinsBefore = core.joins();
        StorageSettings target = settings.withType(StorageType.MYSQL).withServerId(serverId);
        l.send(s, "migrate.started", "from", settings.describe(), "to", target.describe());
        platform.async(() -> {
            String error = null;
            int rows = 0;
            int unsaved = 0;
            try {
                // a change still waiting to be written isn't in the SQLite file yet, so the copy would miss it
                unsaved = storage.flush(migrateFlushMillis);
                if (unsaved == 0) {
                    try (Database to = targetOpener.open(target, platform.dataFolder())) {
                        rows = StorageMigrator.copy(storage.database(), to, serverId, platform.pluginVersion()).total();
                    }
                }
            } catch (StorageException | RuntimeException | Error e) {
                error = e.getMessage() != null ? e.getMessage() : e.toString();
            } finally {
                migrating.set(false);
            }
            String finalError = error;
            int finalRows = rows;
            int finalUnsaved = unsaved;
            platform.sync(() -> {
                if (finalError != null) {
                    l.send(s, "migrate.failed", "error", finalError);
                } else if (finalUnsaved > 0) {
                    l.send(s, "migrate.unsaved", "count", finalUnsaved);
                } else {
                    l.send(s, "migrate.done", "rows", finalRows, "server", serverId);
                    // this server goes on using the SQLite file until it restarts
                    int online = platform.onlinePlayers().size();
                    if (online > 0) {
                        l.send(s, "migrate.players-joined", "count", online);
                    } else if (core.joins() != joinsBefore) {
                        l.send(s, "migrate.joined-during");
                    } else {
                        l.send(s, "migrate.restart-now");
                    }
                }
            });
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] args) {
        if (args.length <= 1) {
            String typed = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.equals("reload") && !s.hasPermission(RELOAD_PERMISSION)
                        || sub.equals("status") && !s.hasPermission(STATUS_PERMISSION)
                        || sub.equals("migrate-storage") && !(s instanceof ConsoleCommandSender)
                        || (sub.equals("drone") || sub.equals("shop") || sub.equals("menu")) && !droneVisible(s)
                        || sub.equals("gun") && !tw.sunlittown.ironroost.gun.GunCommand.anyAllowed(s)) {
                    continue;
                }
                if (sub.startsWith(typed)) {
                    out.add(sub);
                }
            }
            return out;
        }
        if (args[0].equalsIgnoreCase("turret") || args[0].equalsIgnoreCase("turrets")) {
            return turret.onTabComplete(s, command, label + " turret", rest(args));
        }
        if (args[0].equalsIgnoreCase("drone") || args[0].equalsIgnoreCase("drones")) {
            return drone.onTabComplete(s, command, label + " drone", rest(args));
        }
        if (args[0].equalsIgnoreCase("gun") || args[0].equalsIgnoreCase("guns")) {
            return gun.onTabComplete(s, rest(args));
        }
        if (args[0].equalsIgnoreCase("migrate-storage") && s instanceof ConsoleCommandSender) {
            return switch (args.length) {
                case 2 -> List.of("sqlite");
                case 3 -> List.of("mysql");
                default -> List.of();
            };
        }
        return List.of();
    }

    private static String[] rest(String[] args) {
        return args.length <= 1 ? new String[0] : Arrays.copyOfRange(args, 1, args.length);
    }
}
