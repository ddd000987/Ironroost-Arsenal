package tw.sunlittown.ironroost.drone;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.config.Lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /ir drone ...}: summoning and putting away, parking, ammo, friends and target groups for players; unlocking,
 * locking and controllers for admins. Every action goes through {@link DronesCore}, which checks everything again,
 * so a command can't do what the service wouldn't.
 */
public final class DroneCommand implements TabExecutor {

    public static final List<String> SUBCOMMANDS = List.of("help", "menu", "activate", "deactivate", "park", "move", "load",
            "unload", "info", "trust", "untrust", "trusted", "target", "peacekeeping", "shop", "buy", "upgrade", "repair",
            "unlock", "lock", "setlevel", "group", "list", "prune", "controller");
    /** Subcommands for players' own drones (each needs ironroost.drone.use). */
    static final List<String> PLAYER_SUBS = List.of("menu", "activate", "deactivate", "park", "move", "load", "unload", "info",
            "trust", "untrust", "trusted", "target", "peacekeeping", "shop", "buy", "upgrade", "repair");
    public static final String PERM_UNLOCK = "ironroost.drone.command.unlock";
    public static final String PERM_SETLEVEL = "ironroost.drone.command.setlevel";
    public static final String PERM_GROUP = "ironroost.drone.command.group";
    public static final String PERM_LIST_OTHERS = "ironroost.drone.command.list.others";
    public static final String PERM_PRUNE = "ironroost.drone.command.prune";
    public static final String PERM_CONTROLLER = "ironroost.drone.command.controller";
    public static final String PERM_ADMIN = "ironroost.admin";

    private final DronesCore drones;

    public DroneCommand(DronesCore drones) {
        this.drones = drones;
    }

    private Lang lang() {
        return drones.lang();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, Math.min(1, args.length), args.length);
        switch (sub) {
            case "unlock", "lock", "setlevel", "group" -> admin(sender, sub, rest, label);
            case "controller", "give" -> controller(sender, rest, label);
            case "list" -> list(sender, rest, label);
            case "prune" -> prune(sender);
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
        if (s.hasPermission(DronesCore.PERM_USE)) {
            for (String line : List.of("menu", "activate", "deactivate", "park", "move", "load", "unload", "info", "trust", "target",
                    "peacekeeping", "shop", "upgrade", "repair")) {
                s.sendMessage(lang().get("drone.help." + line, "label", label));
            }
        }
        if (s.hasPermission(PERM_UNLOCK)) {
            s.sendMessage(lang().get("drone.help.unlock", "label", label));
        }
        if (s.hasPermission(PERM_SETLEVEL)) {
            s.sendMessage(lang().get("drone.help.setlevel", "label", label));
        }
        if (s.hasPermission(PERM_GROUP)) {
            s.sendMessage(lang().get("drone.help.group", "label", label));
        }
        if (allowed(s, "list")) {
            s.sendMessage(lang().get("drone.help.list", "label", label));
        }
        if (s.hasPermission(PERM_PRUNE)) {
            s.sendMessage(lang().get("drone.help.prune", "label", label));
        }
        if (s.hasPermission(PERM_CONTROLLER)) {
            s.sendMessage(lang().get("drone.help.controller", "label", label));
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
            case "upgrade" -> drones.upgrade(p, type);
            case "repair" -> drones.repair(p, type);
            case "peacekeeping" -> peacekeeping(p, rest);
            case "menu" -> {
                drones.menus().openMain(p);
                yield DronesCore.Answer.ok("none", new Object[0]);
            }
            case "shop" -> {
                drones.menus().openShop(p);
                yield DronesCore.Answer.ok("none", new Object[0]);
            }
            case "load" -> drones.load(p, type);
            case "unload" -> drones.unload(p, type);
            case "trust" -> type == null ? null : drones.trust(p, type);
            case "untrust" -> type == null ? null : drones.untrust(p, type);
            case "target" -> target(p, rest);
            case "trusted" -> {
                trusted(p);
                yield DronesCore.Answer.ok("none", new Object[0]);
            }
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
        if (!v.equals("on") && !v.equals("off")) {
            return null;
        }
        return drones.setTarget(p, rest.length > 2 ? rest[2] : null, c, v.equals("on"));
    }

    /** /ir drone peacekeeping [on|off] [type]: without on or off it switches. */
    private DronesCore.Answer peacekeeping(Player p, String[] rest) {
        Boolean on = null;
        String type = null;
        for (String a : rest) {
            String v = a.toLowerCase(Locale.ROOT);
            if (v.equals("on")) {
                on = true;
            } else if (v.equals("off")) {
                on = false;
            } else {
                type = a;
            }
        }
        return drones.setPeacekeeping(p, type, on);
    }

    private void trusted(Player p) {
        PlayerDrones s = drones.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            lang().send(p, "drone.syncing");
            return;
        }
        if (s.friends().isEmpty()) {
            lang().send(p, "drone.trusted-none");
            return;
        }
        lang().send(p, "drone.trusted-list", "players", String.join(", ", s.friends().values()));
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

    /** One line per drone of a player (their own /ir drone info, or an admin's /ir drone list). */
    private void lines(CommandSender to, PlayerDrones s) {
        lang().send(to, "drone.info-group", "group", s.group());
        for (Drone d : s.drones()) {
            DroneType type = drones.type(d.typeId());
            boolean out = s.active() != null && s.active().drone() == d;
            int max = type == null ? d.level() : type.def().maxLevel(s.group());
            lang().send(to, "drone.info-line", "type", type == null ? d.typeId() : drones.typeName(type),
                    "level", d.level(), "max_level", max, "health", (long) Math.ceil(d.health(drones.maxHealth(s, d))),
                    "max", (long) drones.maxHealth(s, d), "ammo", d.ammo().total(), "capacity", drones.capacity(s, d),
                    "state", lang().get(out ? "drone.state-out" : d.unlocked() ? "drone.state-ready" : "drone.state-locked"),
                    "peace", lang().get(drones.peacekeeping(d) ? "drone.info-peace-on" : "drone.info-peace-off"));
        }
    }

    /** /ir drone list [player]: a player's drones (others' only with the permission, and only while they are here). */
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

    private void prune(CommandSender sender) {
        if (!sender.hasPermission(PERM_PRUNE)) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        lang().send(sender, "drone.pruned", "count", drones.prune());
    }

    /**
     * /ir drone unlock|lock &lt;player&gt; &lt;type&gt;, setlevel &lt;player&gt; &lt;type&gt; &lt;level&gt;, group &lt;player&gt; &lt;group&gt;: for players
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
                if (level < 1) {
                    lang().send(sender, "drone.usage.setlevel", "label", label);
                    return;
                }
                edit = new DroneAdmin.Edit(DroneAdmin.Edit.Kind.SET_LEVEL, rest[1], Integer.toString(level));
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
        drones.admin().apply(rest[0], edit, a -> lang().send(sender, "drone." + a.key(), a.placeholders()));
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
        var item = drones.controller(target);
        if (item == null) {
            lang().send(sender, "drone.cant-spawn");
            return;
        }
        Map<Integer, org.bukkit.inventory.ItemStack> left = target.getInventory().addItem(item);
        for (org.bukkit.inventory.ItemStack i : left.values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), i);
        }
        lang().send(sender, "drone.controller-given", "player", target.getName());
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] args) {
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(c -> c.startsWith(prefix)).filter(c -> allowed(s, c)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        switch (sub) {
            case "activate", "load", "unload", "buy", "upgrade", "repair" -> {
                if (args.length == 2) {
                    out.addAll(drones.types().keySet());
                }
            }
            case "peacekeeping" -> {
                if (args.length == 2) {
                    out.addAll(List.of("on", "off"));
                } else if (args.length == 3) {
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
                } else if (args.length == 4) {
                    out.addAll(drones.types().keySet());
                }
            }
            case "unlock", "lock" -> {
                if (args.length == 2) {
                    drones.platform().onlinePlayers().forEach(p -> out.add(p.getName()));
                } else if (args.length == 3) {
                    out.addAll(drones.types().keySet());
                }
            }
            case "trust", "untrust", "controller", "list" -> {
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
            case "list" -> s.hasPermission(PERM_LIST_OTHERS) || s.hasPermission(DronesCore.PERM_USE);
            default -> s.hasPermission(DronesCore.PERM_USE);
        };
    }

    /** For tests: a player's friends. */
    static Map<UUID, String> friendsOf(DronesCore drones, UUID p) {
        PlayerDrones s = drones.player(p);
        return s == null ? Map.of() : s.friends();
    }
}
