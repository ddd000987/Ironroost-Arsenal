package tw.sunlittown.ironroost.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabExecutor;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.shop.ShopAccess;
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
 * /arsenal (alias /ars): the one command. Players need {@code /ars} (the menu), {@code /ars shop}, {@code /ars turret}
 * and {@code /ars drone}; admins {@code /ars give}, {@code /ars shop open} (for NPCs and command blocks),
 * {@code /ars reload}, {@code /ars status} and, on the console,
 * {@code /ars migrate-storage}. {@code /ars help} and tab completion offer these; the older subcommands still work.
 */
public final class IronroostCommand implements TabExecutor {

    public static final List<String> SUBCOMMANDS = List.of("help", "menu", "shop", "turret", "drone", "ammo", "give", "voucher", "gun", "trust",
            "untrust", "trusted", "reload", "status", "migrate-storage");
    /** What /ars give can give. */
    public static final List<String> GIVE_KINDS = List.of("gun", "turret", "drone", "ammo");
    public static final String RELOAD_PERMISSION = "ironroost.arsenal.command.reload";
    public static final String TRUST_PERMISSION = "ironroost.arsenal.command.trust";
    public static final String VOUCHER_PERMISSION = "ironroost.arsenal.command.voucher";
    public static final String STATUS_PERMISSION = "ironroost.arsenal.command.status";
    /** The optional plugins /ars status reports. */
    public static final List<String> OPTIONAL_PLUGINS = List.of("Vault", "WorldGuard", "Towny", "Lands", "GriefPrevention", "PlaceholderAPI");
    /** Plugins that fight Ironroost-Arsenal's guns for the same keys: /ars status warns when one is installed. */
    public static final List<String> CLASHING_GUN_PLUGINS = List.of("WeaponMechanics");

    private final IronroostCore core;
    private final TurretCommand turret;
    private final tw.sunlittown.ironroost.drone.DroneCommand drone;
    private final tw.sunlittown.ironroost.gun.GunCommand gun;

    /** Opens the database /ars migrate-storage copies into. */
    @FunctionalInterface
    public interface TargetOpener {
        Database open(StorageSettings settings, java.nio.file.Path dataFolder) throws StorageException;
    }

    private TargetOpener targetOpener = Database::open;
    private long migrateFlushMillis = 10_000;
    /** True while /ars migrate-storage is copying: a second copy into the same empty database would collide. */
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
            case "shop" -> shop(sender, label, rest(args));
            case "give" -> give(sender, command, label, rest(args));
            case "voucher" -> voucher(sender, label, rest(args));
            case "ammo" -> ammo(sender, label);
            case "turret", "turrets" -> turret.onCommand(sender, command, label + " turret", rest(args));
            case "drone", "drones" -> drone.onCommand(sender, command, label + " drone", rest(args));
            case "gun", "guns" -> gun.onCommand(sender, command, label + " gun", rest(args));
            case "reload" -> turret.onCommand(sender, command, label + " turret", new String[] {"reload"});
            case "trust", "untrust", "trusted" -> trust(sender, sub, label, rest(args));
            case "status" -> status(sender);
            case "migrate-storage" -> migrate(sender, label, rest(args));
            default -> lang().send(sender, "command.unknown", "label", label);
        }
        return true;
    }

    /** A command of its own that stands for {@code /ars <sub>} (/drone and the config.yml shortcuts). */
    public TabExecutor shortcut(String sub) {
        return new TabExecutor() {
            @Override
            public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
                if (sub.equals("drone")) {
                    return drone.onCommand(sender, command, "drone", args); // its texts say /drone, not /ars drone
                }
                return IronroostCommand.this.onCommand(sender, command, "ars", CommandAliases.expand(sub, args));
            }

            @Override
            public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
                return IronroostCommand.this.onTabComplete(sender, command, "ars",
                        CommandAliases.expand(sub, args.length == 0 ? new String[] {""} : args));
            }
        };
    }

    private Lang lang() {
        return core.turrets().lang();
    }

    /**
     * /ars shop [guns|turrets|drones|ammo]: that tab of the shop, else the first one there is; or
     * /ars shop open &lt;store&gt; &lt;player&gt;.
     */
    private void shop(CommandSender s, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("open")) {
            openStore(s, label, rest(args));
        } else if (s instanceof org.bukkit.entity.Player p) {
            core.shopMenus().open(p, args.length == 0 ? null : tw.sunlittown.ironroost.shop.ShopMenus.Tab.parse(args[0]));
        } else {
            lang().send(s, "command.players-only");
        }
    }

    /** True for those who may open a store for a player: the console, command blocks and command.shop.open. */
    private static boolean mayOpenStores(CommandSender s) {
        return s instanceof ConsoleCommandSender || s instanceof org.bukkit.command.BlockCommandSender
                || s.hasPermission(ShopAccess.PERM_OPEN);
    }

    /** /ars shop open &lt;store&gt; &lt;player&gt;: opens that store for the player, who must be allowed to use it. */
    private void openStore(CommandSender s, String label, String[] args) {
        if (!mayOpenStores(s)) {
            lang().send(s, "command.no-permission");
            return;
        }
        if (args.length != 2) {
            lang().send(s, "shop.usage-open", "label", label);
            return;
        }
        var stores = core.turrets().shopAccess().stores();
        String store = args[0].toLowerCase(Locale.ROOT);
        if (!stores.contains(store)) {
            lang().send(s, "shop.unknown-store", "store", args[0], "list", stores.isEmpty() ? "-" : String.join(", ", stores));
            return;
        }
        org.bukkit.entity.Player to = core.platform().player(args[1]);
        if (to == null) {
            lang().send(s, "command.player-not-found", "player", args[1]);
            return;
        }
        if (!core.shopMenus().openStore(to, store)) {
            lang().send(s, "shop.refused", "player", to.getName(), "store", store);
            if (s != to) {
                lang().send(to, "shop.closed");
            }
        }
    }

    /** True if there is a tab of the shop this player can open by command. */
    private boolean shopsHere(CommandSender s) {
        return s instanceof org.bukkit.entity.Player p && !core.turrets().shopAccess().tabs(p, null).isEmpty();
    }

    /** True if {@code shop open} is for this sender: they may, and there is a store to open. */
    private boolean opensStores(CommandSender s) {
        return mayOpenStores(s) && !core.turrets().shopAccess().stores().isEmpty();
    }

    /** The permission of the old command that gives this kind: /ars give adds no way around any of them. */
    public static boolean mayGive(CommandSender s, String kind) {
        return switch (kind) {
            case "gun" -> s.hasPermission(tw.sunlittown.ironroost.gun.GunsCore.PERM_GIVE);
            case "turret" -> s.hasPermission(TurretCommand.PERM_GIVE);
            case "drone" -> s.hasPermission(tw.sunlittown.ironroost.drone.DroneCommand.PERM_UNLOCK);
            case "ammo" -> s.hasPermission(TurretCommand.PERM_GIVE_AMMO)
                    || s.hasPermission(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO);
            default -> false;
        };
    }

    private static boolean mayGiveSomething(CommandSender s) {
        return GIVE_KINDS.stream().anyMatch(k -> mayGive(s, k));
    }

    /**
     * /ars give &lt;player&gt; &lt;gun|turret|drone|ammo&gt; &lt;name&gt; [amount]: runs the old command of that kind (/ars gun give,
     * /ars turret give, /ars drone unlock, /ars turret giveammo or /ars gun ammo), with its checks and messages.
     */
    private void give(CommandSender s, Command command, String label, String[] args) {
        String kind = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        boolean known = GIVE_KINDS.contains(kind);
        if (!mayGiveSomething(s) || known && !mayGive(s, kind)) {
            lang().send(s, "command.no-permission");
            return;
        }
        // a drone is unlocked, not counted
        if (!known || args.length < 3 || args.length > (kind.equals("drone") ? 3 : 4)) {
            lang().send(s, "root-give.usage", "label", label);
            return;
        }
        String[] old = args.clone(); // becomes the old command's: <subcommand> <player> <name> [amount]
        old[1] = args[0];
        switch (kind) {
            case "gun" -> {
                old[0] = "give";
                gun.onCommand(s, command, label + " gun", old);
            }
            case "turret" -> {
                old[0] = "give";
                turret.onCommand(s, command, label + " turret", old);
            }
            case "drone" -> drone.onCommand(s, command, label + " drone", new String[] {"unlock", args[0], args[2]});
            default -> {
                if (s.hasPermission(TurretCommand.PERM_GIVE_AMMO)) {
                    old[0] = "giveammo";
                    turret.onCommand(s, command, label + " turret", old);
                } else {
                    old[0] = "ammo";
                    gun.onCommand(s, command, label + " gun", old);
                }
            }
        }
    }

    /** /ars voucher give &lt;player&gt; &lt;amount&gt;: arsenal vouchers for a player, also from the console (reward plugins). */
    private void voucher(CommandSender s, String label, String[] args) {
        if (!s.hasPermission(VOUCHER_PERMISSION)) {
            lang().send(s, "command.no-permission");
            return;
        }
        if (args.length != 3 || !args[0].equalsIgnoreCase("give")) {
            lang().send(s, "voucher.usage", "label", label);
            return;
        }
        var purse = core.turrets().purse();
        if (!purse.vouchersOn()) {
            lang().send(s, "voucher.disabled");
            return;
        }
        org.bukkit.entity.Player to = core.platform().player(args[1]);
        if (to == null) {
            lang().send(s, "command.player-not-found", "player", args[1]);
            return;
        }
        int max = core.turrets().settings().giveMaxAmount() * 64;
        int amount = args[2].matches("\\d{1,9}") ? Integer.parseInt(args[2]) : 0;
        if (amount < 1 || amount > max) {
            lang().send(s, "command.bad-amount", "max", max);
            return;
        }
        purse.give(to, amount);
        core.turrets().tradeLog().gave(s, to, "vouchers", "voucher", amount, 0);
        lang().send(s, "voucher.given", "player", to.getName(), "amount", amount);
        if (s != to) {
            lang().send(to, "voucher.received", "amount", amount);
        }
    }

    /** /ars ammo: the ammo kinds (their item and rounds per item), and for admins how to give them. */
    private void ammo(CommandSender s, String label) {
        Lang l = lang();
        var catalog = core.turrets().ammo().catalog();
        l.send(s, "root-ammo.header");
        for (var a : catalog.items().values()) {
            s.sendMessage(l.message("root-ammo.line", "id", a.id(), "item", core.turrets().ammo().name(a, l), "material", a.material(),
                    "rounds", a.rounds()));
        }
        if (s.hasPermission("ironroost.arsenal.turret.command.giveammo")) {
            s.sendMessage(l.message("root-ammo.give", "label", label));
        }
        if (s.hasPermission(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO)) {
            s.sendMessage(l.message("gun.help.ammo", "label", label + " gun"));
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
        boolean player = s instanceof org.bukkit.entity.Player;
        boolean console = s instanceof ConsoleCommandSender;
        boolean drones = droneVisible(s);
        s.sendMessage(lang.message("root-help.help", "label", label));
        if (player) {
            s.sendMessage(lang.message("root-help.menu", "label", label));
            if (shopsHere(s)) {
                s.sendMessage(lang.message("root-help.shop-tabs", "label", label));
            }
            s.sendMessage(lang.message("root-help.turret-mine", "label", label));
            if (drones) {
                s.sendMessage(lang.message("root-help.drone-mine", "label", label));
            }
        }
        if (console || TurretCommand.anyAdmin(s)) {
            s.sendMessage(lang.message("root-help.turret", "label", label));
        }
        if (drones && (console || tw.sunlittown.ironroost.drone.DroneCommand.anyAdmin(s))) {
            s.sendMessage(lang.message("root-help.drone", "label", label));
        }
        if (mayGiveSomething(s)) {
            s.sendMessage(lang.message("root-help.give", "label", label));
        }
        if (opensStores(s)) {
            s.sendMessage(lang.message("root-help.shop-open", "label", label));
        }
        if (s.hasPermission(VOUCHER_PERMISSION) && core.turrets().purse().vouchersOn()) {
            s.sendMessage(lang.message("root-help.voucher", "label", label));
        }
        if (s.hasPermission(tw.sunlittown.ironroost.gun.GunCommand.PERM_PACK)) {
            s.sendMessage(lang.message("root-help.gun-pack", "label", label));
        }
        if (s.hasPermission(RELOAD_PERMISSION)) {
            s.sendMessage(lang.message("root-help.reload", "label", label));
        }
        if (s.hasPermission(STATUS_PERMISSION)) {
            s.sendMessage(lang.message("root-help.status", "label", label));
        }
        if (console) {
            s.sendMessage(lang.message("root-help.migrate", "label", label));
        }
    }

    /** /ars trust|untrust &lt;player&gt; and /ars trusted: the player's own trusted list, for their turrets, drones and guns. */
    private void trust(CommandSender s, String sub, String label, String[] args) {
        var edits = core.turrets().trustEdits();
        if (!(s instanceof org.bukkit.entity.Player p)) {
            lang().send(s, "command.players-only");
        } else if (!p.hasPermission(TRUST_PERMISSION)) {
            lang().send(p, "command.no-permission");
        } else if (sub.equals("trusted")) {
            edits.show(p);
        } else if (args.length != 1) {
            lang().send(p, "usage." + sub, "label", label);
        } else if (sub.equals("trust")) {
            edits.add(p, args[0]);
        } else {
            edits.remove(p, args[0]);
        }
    }

    private void status(CommandSender s) {
        if (!s.hasPermission(STATUS_PERMISSION)) {
            lang().send(s, "command.no-permission");
            return;
        }
        statusLines().forEach(s::sendMessage);
    }

    /** What /ars status says, a line each. */
    public List<net.kyori.adventure.text.Component> statusLines() {
        List<net.kyori.adventure.text.Component> out = new ArrayList<>();
        Lang l = lang();
        Platform platform = core.platform();
        out.add(l.get("status.header", "version", platform.pluginVersion()));
        StorageService storage = core.turrets().storage();
        if (storage != null) {
            StorageService.Status st = storage.status();
            out.add(l.get("status.storage", "where", st.where()));
            out.add(l.get("status.server", "server", st.serverId(),
                    "mode", l.get(st.shared() ? "status.mode-shared" : "status.mode-standalone")));
            out.add(st.connected() ? l.get("status.database-ok")
                    : l.get("status.database-down", "error", st.lastError() == null ? "?" : st.lastError()));
            out.add(l.get("status.writes", "count", st.pendingWrites()));
            if (st.shared()) {
                out.add(l.get("status.leases", "held", st.leasesHeld(), "waiting", st.playersWaiting()));
                out.add(l.get("status.servers", "count", st.otherServers()));
                out.add(st.configMismatches().isEmpty() ? l.get("status.config-same")
                        : l.get("status.config-different", "servers", String.join("; ", st.configMismatches())));
            }
        }
        out.add(l.get("status.turrets", "here", core.turrets().turrets().size()));
        out.add(l.get("status.drones", "out", core.drones().activeCount(),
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
        out.add(l.get("status.guns", "count", core.guns().registry().types().size(),
                "state", l.get(core.guns().settings().enabled() ? "status.guns-on" : "status.guns-off")));
        java.util.List<String> moneyGuns = core.guns().reloading().moneyGunsWithoutEconomy();
        if (!moneyGuns.isEmpty()) {
            out.add(l.get("status.guns-money", "guns", String.join(", ", moneyGuns)));
        }
        var scoping = core.guns().scoping();
        out.add(l.get("status.guns-zoom", "method", l.get("status.zoom-method." + scoping.method().key())));
        java.util.List<String> capped = scoping.cappedGuns();
        if (!capped.isEmpty()) {
            out.add(l.get("status.guns-zoom-capped", "guns", String.join(", ", capped)));
        }
        out.add(l.get("status.plugins", "plugins", plugins));
        java.util.List<String> addons = core.turrets().protectionAddons();
        if (!addons.isEmpty()) {
            out.add(l.get("status.protection-addons", "plugins", String.join(", ", addons)));
        }
        for (String clash : CLASHING_GUN_PLUGINS) {
            if (platform.hasPlugin(clash)) {
                out.add(l.get("status.gun-plugin-clash", "name", clash));
            }
        }
        java.util.List<String> missing = core.turrets().protection().missingRequired();
        if (!missing.isEmpty()) {
            out.add(l.get("status.protection-required", "plugins", String.join(", ", missing)));
        }
        return out;
    }

    /** /ars migrate-storage sqlite mysql &lt;server-id&gt;: copies everything from this server's SQLite file to MySQL. */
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
                boolean offered = switch (sub) {
                    case "menu", "ammo", "trust", "untrust", "trusted" -> false; // the menus do these; all still work
                    case "shop" -> shopsHere(s) || opensStores(s);
                    case "drone" -> droneVisible(s);
                    case "give" -> mayGiveSomething(s);
                    case "voucher" -> s.hasPermission(VOUCHER_PERMISSION) && core.turrets().purse().vouchersOn();
                    case "gun" -> s.hasPermission(tw.sunlittown.ironroost.gun.GunCommand.PERM_PACK);
                    case "reload" -> s.hasPermission(RELOAD_PERMISSION);
                    case "status" -> s.hasPermission(STATUS_PERMISSION);
                    case "migrate-storage" -> s instanceof ConsoleCommandSender;
                    default -> true;
                };
                if (offered && sub.startsWith(typed)) {
                    out.add(sub);
                }
            }
            return out;
        }
        if (args[0].equalsIgnoreCase("shop")) {
            return completeShop(s, rest(args));
        }
        if (args.length == 2 && s instanceof org.bukkit.entity.Player p && s.hasPermission(TRUST_PERMISSION)) {
            java.util.Collection<String> names = switch (args[0].toLowerCase(Locale.ROOT)) {
                case "trust" -> core.platform().onlinePlayers().stream().map(org.bukkit.entity.Player::getName).toList();
                case "untrust" -> core.turrets().trust().of(p.getUniqueId()).values();
                default -> List.of();
            };
            if (!names.isEmpty()) {
                return names.stream().filter(n -> n.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            }
        }
        if (args[0].equalsIgnoreCase("voucher") && s.hasPermission(VOUCHER_PERMISSION)) {
            java.util.stream.Stream<String> options = args.length == 2 ? java.util.stream.Stream.of("give")
                    : args.length == 3 ? core.platform().onlinePlayers().stream().map(org.bukkit.entity.Player::getName) : java.util.stream.Stream.of();
            return options.filter(o -> o.toLowerCase(Locale.ROOT).startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
        }
        if (args[0].equalsIgnoreCase("give")) {
            return completeGive(s, rest(args));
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

    /** Completion for /ars shop: the tabs the sender can open, or open, a store and a player. */
    private List<String> completeShop(CommandSender s, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            if (s instanceof org.bukkit.entity.Player p) {
                core.turrets().shopAccess().tabs(p, null).forEach(t -> options.add(t.key()));
            }
            if (opensStores(s)) {
                options.add("open");
            }
        } else if (args[0].equalsIgnoreCase("open") && opensStores(s)) {
            if (args.length == 2) {
                options.addAll(core.turrets().shopAccess().stores());
            } else if (args.length == 3) {
                core.platform().onlinePlayers().forEach(p -> options.add(p.getName()));
            }
        }
        String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    /** Completion for /ars give: the player, a kind the sender may give, then the names of that kind. */
    private List<String> completeGive(CommandSender s, String[] args) {
        if (!mayGiveSomething(s)) {
            return List.of();
        }
        java.util.Collection<String> options = List.of();
        if (args.length == 1) {
            options = core.platform().onlinePlayers().stream().map(org.bukkit.entity.Player::getName).toList();
        } else if (args.length == 2) {
            options = GIVE_KINDS.stream().filter(k -> mayGive(s, k)).toList();
        } else if (args.length == 3 && mayGive(s, args[1].toLowerCase(Locale.ROOT))) {
            options = switch (args[1].toLowerCase(Locale.ROOT)) {
                case "gun" -> core.guns().registry().all().keySet();
                case "turret" -> core.turrets().types().ids();
                case "drone" -> core.drones().types().keySet();
                default -> core.turrets().ammo().catalog().sellableCodes();
            };
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    private static String[] rest(String[] args) {
        return args.length <= 1 ? new String[0] : Arrays.copyOfRange(args, 1, args.length);
    }
}
