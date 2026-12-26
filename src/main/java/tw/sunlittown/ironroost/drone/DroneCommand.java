package tw.sunlittown.ironroost.drone;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * {@code /ars drone ...}: summoning and putting away, parking, ammo and target groups for players; unlocking,
 * locking and controllers for admins. Every action goes through {@link DronesCore}, which checks everything again,
 * so a command can't do what the service wouldn't.
 */
public final class DroneCommand implements TabExecutor {

    public static final List<String> SUBCOMMANDS = List.of("help", "menu", "activate", "deactivate", "park", "move", "load",
            "unload", "info", "target", "mode", "shop", "buy", "upgrade", "repair",
            "unlock", "lock", "setlevel", "group", "list", "prune", "controller", "item");
    /** Subcommands for players' own drones (each needs ironroost.arsenal.drone.use). */
    static final List<String> PLAYER_SUBS = List.of("menu", "activate", "deactivate", "park", "move", "load", "unload", "info",
            "target", "mode", "shop", "buy", "upgrade", "repair");
    /** The subcommands help and tab completion offer (to those who may use them); menus do the rest for players. */
    static final List<String> SHOWN = List.of("lock", "setlevel", "group", "list", "prune", "controller", "item");
    public static final String PERM_UNLOCK = "ironroost.arsenal.drone.command.unlock";
    public static final String PERM_SETLEVEL = "ironroost.arsenal.drone.command.setlevel";
    public static final String PERM_GROUP = "ironroost.arsenal.drone.command.group";
    public static final String PERM_LIST_OTHERS = "ironroost.arsenal.drone.command.list.others";
    public static final String PERM_PRUNE = "ironroost.arsenal.drone.command.prune";
    public static final String PERM_CONTROLLER = "ironroost.arsenal.drone.command.controller";
    public static final String PERM_ITEM = "ironroost.arsenal.drone.command.item";
    public static final String PERM_ADMIN = "ironroost.arsenal.admin";

    private final DronesCore drones;

    public DroneCommand(DronesCore drones) {
        this.drones = drones;
    }

    /** True if the sender has a drone command of an admin's. */
    public static boolean anyAdmin(CommandSender s) {
        return List.of(PERM_UNLOCK, PERM_SETLEVEL, PERM_GROUP, PERM_LIST_OTHERS, PERM_PRUNE, PERM_CONTROLLER, PERM_ITEM)
                .stream().anyMatch(s::hasPermission);
    }

    private Lang lang() {
        return drones.lang();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // without arguments a player gets their drone's page (""), the console the help
        String sub = args.length == 0 ? (sender instanceof Player ? "" : "help") : args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, Math.min(1, args.length), args.length);
        switch (sub) {
            case "unlock", "lock", "setlevel", "group" -> admin(sender, sub, rest, label);
            case "controller", "give" -> controller(sender, rest, label);
            case "list" -> list(sender, rest, label);
            case "prune" -> prune(sender);
            case "item" -> item(sender, rest, label);
            case "help" -> help(sender, label);
            default -> {
                if (!(sender instanceof Player p)) {
                    lang().send(sender, "drone.players-only");
                    return true;
                }
                if (!p.hasPermission(DronesCore.PERM_USE)) {
                    lang().send(p, "drone.no-permission", "type", "");
                    return true;
                }
                player(p, sub, rest, label);
            }
        }
        return true;
    }

    private void help(CommandSender s, String label) {
        lang().send(s, "drone.help.header");
        if (s instanceof Player && s.hasPermission(DronesCore.PERM_USE)) {
            s.sendMessage(lang().message("drone.help.page", "label", label));
        }
        for (String sub : SHOWN) {
            if (allowed(s, sub)) {
                s.sendMessage(lang().message("drone.help." + sub, "label", label));
            }
        }
    }

    private void player(Player p, String sub, String[] rest, String label) {
        String type = rest.length > 0 ? rest[0] : null;
        DronesCore.Answer a = switch (sub) {
            case "activate", "summon" -> type == null ? null : drones.summon(p, type);
            case "deactivate", "remove" -> drones.deactivate(p);
            case "park" -> drones.park(p);
            case "move" -> drones.move(p);
            case "buy" -> type == null ? null : drones.buy(p, type);
            case "upgrade" -> upgrade(p, rest);
            case "repair" -> drones.repair(p, type);
            case "mode" -> mode(p, rest);
            case "" -> {
                drones.menus().openInUse(p);
                yield DronesCore.Answer.ok("none", new Object[0]);
            }
            case "menu" -> {
                drones.menus().openMain(p);
                yield DronesCore.Answer.ok("none", new Object[0]);
            }
            case "shop" -> {
                drones.menus().openShop(p);
                yield DronesCore.Answer.ok("none", new Object[0]);
            }
            case "load" -> drones.ammo().load(p, type);
            case "unload" -> drones.ammo().unload(p, type);
            case "target" -> target(p, rest);
            case "info" -> {
                info(p);
                yield DronesCore.Answer.ok("none", new Object[0]);
            }
            default -> null;
        };
        if (a == null) {
            lang().send(p, "drone.usage." + (SUBCOMMANDS.contains(sub) ? sub : "help"), "label", label);
        } else if (!"none".equals(a.key())) {
            drones.tell(p, a);
        }
    }

    private DronesCore.Answer target(Player p, String[] rest) {
        if (rest.length < 2) {
            return null;
        }
        TargetCategory c = TargetCategory.parse(rest[0]);
        if (c == null) {
            return null;
        }
        String v = rest[1].toLowerCase(Locale.ROOT);
        if (c == TargetCategory.PLAYERS && v.equals(PlayerTargets.FIRST.key())) {
            return drones.orders().setPlayers(p, rest.length > 2 ? rest[2] : null, PlayerTargets.FIRST);
        }
        if (!v.equals("on") && !v.equals("off")) {
            return null;
        }
        return drones.orders().setTarget(p, rest.length > 2 ? rest[2] : null, c, v.equals("on"));
    }

    /** /ars drone mode [type] &lt;alert|guard|hold&gt;. */
    private DronesCore.Answer mode(Player p, String[] rest) {
        if (rest.length < 1 || rest.length > 2) {
            return null;
        }
        AttackMode mode = AttackMode.parse(rest[rest.length - 1]);
        return mode == null ? null : drones.orders().setMode(p, rest.length == 2 ? rest[0] : null, mode);
    }

    private void info(Player p) {
        PlayerDrones s = drones.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            lang().send(p, "drone.syncing");
            return;
        }
        if (s.drones().isEmpty()) {
            lang().send(p, "drone.info-none");
            return;
        }
        lines(p, s);
    }

    /** One line per drone of a player (their own /ars drone info, or an admin's /ars drone list). */
    private void lines(CommandSender to, PlayerDrones s) {
        lang().send(to, "drone.info-group", "group", s.group());
        for (Drone d : s.drones()) {
            DroneType type = drones.type(d.typeId());
            boolean out = s.active() != null && s.active().drone() == d;
            int max = type == null ? d.level() : type.def().maxLevel(s.group());
            int[] had = drones.upgrades(s, d);
            lang().send(to, "drone.info-line", "type", type == null ? d.typeId() : drones.typeName(type),
                    "level", d.level(), "max_level", max, "upgrades", had[0], "max_upgrades", had[1], "health", (long) Math.ceil(d.health(drones.maxHealth(s, d))),
                    "max", (long) drones.maxHealth(s, d), "ammo", drones.ammo().ammoShown(d), "capacity", drones.capacity(s, d),
                    "state", lang().get(out ? "drone.state-out" : d.unlocked() ? "drone.state-ready" : "drone.state-locked"),
                    "mode", lang().get("drone.attack-mode." + drones.orders().mode(d).key()));
        }
    }

    /** /ars drone list [player]: a player's drones (others' only with the permission, and only while they are here). */
    private void list(CommandSender sender, String[] rest, String label) {
        Player target = rest.length > 0 ? drones.platform().player(rest[0]) : sender instanceof Player p ? p : null;
        if (rest.length == 0 && target == null) {
            lang().send(sender, "drone.usage.list", "label", label);
            return;
        }
        boolean own = sender instanceof Player p && target != null && p.getUniqueId().equals(target.getUniqueId());
        if (!sender.hasPermission(PERM_LIST_OTHERS) && (!own || !sender.hasPermission(DronesCore.PERM_USE))) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        if (target == null) {
            lang().send(sender, "drone.target-offline", "player", rest[0]);
            return;
        }
        PlayerDrones s = drones.player(target.getUniqueId());
        if (s == null || !s.ready()) {
            lang().send(sender, "drone.target-syncing", "player", target.getName());
            return;
        }
        lang().send(sender, "drone.list-header", "player", target.getName());
        if (s.drones().isEmpty()) {
            lang().send(sender, "drone.info-none");
            return;
        }
        lines(sender, s);
    }

    /** /ars drone upgrade [type] [item]: a drone with several things to upgrade opens their page when none is named. */
    private DronesCore.Answer upgrade(Player p, String[] rest) {
        String type = null;
        UpgradeTrack track = null;
        for (String word : rest) {
            UpgradeTrack t = UpgradeTrack.of(word.toLowerCase(Locale.ROOT));
            if (t != null) {
                track = t;
            } else {
                type = word;
            }
        }
        DronesCore.Answer a = drones.upgrade(p, type, track);
        PlayerDrones s = drones.player(p.getUniqueId());
        Drone d = s == null ? null : drones.chosen(s, type);
        if (track == null && a.key().equals("upgrade.which") && d != null) {
            drones.menus().openUpgrades(p, d.typeId());
            return DronesCore.Answer.ok("none", new Object[0]);
        }
        return a;
    }

    private void prune(CommandSender sender) {
        if (!sender.hasPermission(PERM_PRUNE)) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        lang().send(sender, "drone.pruned", "count", drones.prune());
    }

    /**
     * /ars drone unlock|lock &lt;player&gt; &lt;type&gt;, setlevel &lt;player&gt; &lt;type&gt; &lt;level&gt; [item], group &lt;player&gt; &lt;group&gt;: for players
     * online here or offline (written to the database; refused for a player online on another server).
     */
    private void admin(CommandSender sender, String sub, String[] rest, String label) {
        String perm = switch (sub) {
            case "setlevel" -> PERM_SETLEVEL;
            case "group" -> PERM_GROUP;
            default -> PERM_UNLOCK;
        };
        if (!sender.hasPermission(perm)) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        int needed = sub.equals("setlevel") ? 3 : 2;
        if (rest.length < needed) {
            lang().send(sender, "drone.usage." + sub, "label", label);
            return;
        }
        DroneAdmin.Edit edit;
        switch (sub) {
            case "unlock" -> edit = new DroneAdmin.Edit(DroneAdmin.Edit.Kind.UNLOCK, rest[1], null);
            case "lock" -> edit = new DroneAdmin.Edit(DroneAdmin.Edit.Kind.LOCK, rest[1], null);
            case "setlevel" -> {
                int level;
                try {
                    level = Integer.parseInt(rest[2]);
                } catch (NumberFormatException e) {
                    level = 0;
                }
                UpgradeTrack track = rest.length > 3 ? UpgradeTrack.of(rest[3].toLowerCase(Locale.ROOT)) : null;
                if (level < 1 || rest.length > 3 && track == null) {
                    lang().send(sender, "drone.usage.setlevel", "label", label);
                    return;
                }
                edit = new DroneAdmin.Edit(DroneAdmin.Edit.Kind.SET_LEVEL, rest[1], Integer.toString(level), track);
            }
            default -> {
                String g = rest[1].toLowerCase(Locale.ROOT);
                if (!g.matches("[a-z0-9_-]{1,32}")) {
                    lang().send(sender, "drone.usage.group", "label", label);
                    return;
                }
                edit = new DroneAdmin.Edit(DroneAdmin.Edit.Kind.GROUP, null, g);
            }
        }
        drones.admin().apply(rest[0], edit, a -> {
            if (a.ok()) {
                logAdmin(sender, rest[0], edit, a);
            }
            lang().send(sender, "drone." + a.key(), a.placeholders());
        });
    }

    /** The trade log's line for a change that hands something out: a drone unlocked or a level set. */
    private void logAdmin(CommandSender sender, String name, DroneAdmin.Edit edit, DronesCore.Answer done) {
        if (edit.kind() != DroneAdmin.Edit.Kind.UNLOCK && edit.kind() != DroneAdmin.Edit.Kind.SET_LEVEL) {
            return;
        }
        Player online = drones.platform().player(name);
        var known = online != null ? null : drones.platform().knownPlayer(name);
        if (online == null && known == null) {
            return;
        }
        java.util.UUID id = online != null ? online.getUniqueId() : known.id();
        String to = online != null ? online.getName() : known.name();
        String type = edit.type().toLowerCase(Locale.ROOT);
        var log = drones.turrets().tradeLog();
        if (edit.kind() == DroneAdmin.Edit.Kind.UNLOCK) {
            log.gave(sender, id, to, "drone-unlock", type, 1, 0);
            return;
        }
        int level = Integer.parseInt(edit.value());
        Object[] ph = done.placeholders();
        for (int i = 0; i + 1 < ph.length; i += 2) {
            if (ph[i].equals("level")) {
                level = (Integer) ph[i + 1]; // the level really set, kept within the type's levels
            }
        }
        log.gave(sender, id, to, "drone-level", edit.track() == null ? type : type + ":" + edit.track().id(), 1, level);
    }

    /** /ars drone item &lt;player&gt; &lt;type&gt; [level]: gives a drone as an item, every upgrade at that level. */
    private void item(CommandSender sender, String[] rest, String label) {
        if (!sender.hasPermission(PERM_ITEM)) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        if (rest.length < 2 || rest.length > 3 || rest.length == 3 && !rest[2].matches("[1-9]\\d{0,2}")) {
            lang().send(sender, "drone.usage.item", "label", label);
            return;
        }
        Player target = drones.platform().player(rest[0]);
        DroneType type = drones.type(rest[1]);
        if (target == null) {
            lang().send(sender, "drone.target-offline", "player", rest[0]);
        } else if (type == null) {
            lang().send(sender, "drone.unknown-type", "type", rest[1]);
        } else {
            int level = rest.length == 3 ? Integer.parseInt(rest[2]) : 1;
            drones.loose().make(target, type, level, made -> {
                if (made) {
                    drones.turrets().tradeLog().gave(sender, target, "drone", type.id(), 1, level);
                }
                lang().send(sender, made ? "drone.loose.item-given" : "drone.storage-busy", "player", target.getName(),
                        "type", drones.typeName(type));
            });
        }
    }

    private void controller(CommandSender sender, String[] rest, String label) {
        if (!sender.hasPermission(PERM_CONTROLLER)) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        if (rest.length == 0 && !(sender instanceof Player)) {
            lang().send(sender, "drone.usage.controller", "label", label);
            return;
        }
        Player target = rest.length > 0 ? drones.platform().player(rest[0]) : (Player) sender;
        if (target == null) {
            lang().send(sender, "drone.target-offline", "player", rest[0]);
            return;
        }
        if (!drones.control().give(target)) {
            lang().send(sender, "drone.cant-spawn");
            return;
        }
        drones.turrets().tradeLog().gave(sender, target, "controller", "controller", 1, 0);
        lang().send(sender, "drone.controller-given", "player", target.getName());
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] args) {
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return SHOWN.stream().filter(c -> c.startsWith(prefix)).filter(c -> allowed(s, c)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        switch (sub) {
            case "activate", "load", "unload", "buy", "upgrade", "repair" -> {
                if (args.length == 2) {
                    out.addAll(drones.types().keySet());
                } else if (args.length == 3 && sub.equals("upgrade")) {
                    out.addAll(UpgradeTrack.ids());
                }
            }
            case "mode" -> {
                if (args.length == 2 || args.length == 3 && AttackMode.parse(args[1]) == null) {
                    for (AttackMode m : AttackMode.values()) {
                        out.add(m.key());
                    }
                }
                if (args.length == 2) {
                    out.addAll(drones.types().keySet());
                }
            }
            case "setlevel" -> {
                if (args.length == 2) {
                    drones.platform().onlinePlayers().forEach(p -> out.add(p.getName()));
                } else if (args.length == 3) {
                    out.addAll(drones.types().keySet());
                } else if (args.length == 4) {
                    out.addAll(List.of("1", "2", "3", "4", "5"));
                } else if (args.length == 5) {
                    out.addAll(UpgradeTrack.ids());
                }
            }
            case "group" -> {
                if (args.length == 2) {
                    drones.platform().onlinePlayers().forEach(p -> out.add(p.getName()));
                } else if (args.length == 3) {
                    out.add("default");
                    out.addAll(drones.settings().players().permissionGroups());
                }
            }
            case "target" -> {
                if (args.length == 2) {
                    for (TargetCategory c : TargetCategory.values()) {
                        out.add(c.key());
                    }
                } else if (args.length == 3) {
                    out.addAll(List.of("on", "off"));
                    if (args[1].equalsIgnoreCase(TargetCategory.PLAYERS.key())) {
                        out.add(PlayerTargets.FIRST.key());
                    }
                } else if (args.length == 4) {
                    out.addAll(drones.types().keySet());
                }
            }
            case "unlock", "lock", "item" -> {
                if (args.length == 2) {
                    drones.platform().onlinePlayers().forEach(p -> out.add(p.getName()));
                } else if (args.length == 3) {
                    out.addAll(drones.types().keySet());
                }
            }
            case "controller", "list" -> {
                if (args.length == 2) {
                    drones.platform().onlinePlayers().forEach(p -> out.add(p.getName()));
                }
            }
            default -> { }
        }
        return out.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(last)).toList();
    }

    /** True if the sender may use this subcommand (tab completion offers only those). */
    static boolean allowed(CommandSender s, String sub) {
        return switch (sub) {
            case "help" -> true;
            case "unlock", "lock" -> s.hasPermission(PERM_UNLOCK);
            case "setlevel" -> s.hasPermission(PERM_SETLEVEL);
            case "group" -> s.hasPermission(PERM_GROUP);
            case "prune" -> s.hasPermission(PERM_PRUNE);
            case "controller" -> s.hasPermission(PERM_CONTROLLER);
            case "item" -> s.hasPermission(PERM_ITEM);
            case "list" -> s.hasPermission(PERM_LIST_OTHERS) || s.hasPermission(DronesCore.PERM_USE);
            default -> s.hasPermission(DronesCore.PERM_USE);
        };
    }
}
