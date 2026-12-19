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

    public static final List<String> SUBCOMMANDS = List.of("help", "activate", "deactivate", "park", "load", "unload",
            "info", "trust", "untrust", "trusted", "target", "unlock", "lock", "controller");
    public static final String PERM_UNLOCK = "ironroost.drone.command.unlock";
    public static final String PERM_CONTROLLER = "ironroost.drone.command.controller";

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
            case "unlock", "lock" -> admin(sender, sub, rest);
            case "controller" -> controller(sender, rest);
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
        for (String line : List.of("activate", "deactivate", "park", "load", "unload", "info", "trust", "target")) {
            s.sendMessage(lang().get("drone.help." + line, "label", label));
        }
        if (s.hasPermission(PERM_UNLOCK)) {
            s.sendMessage(lang().get("drone.help.unlock", "label", label));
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
        for (Drone d : s.drones()) {
            DroneType type = drones.type(d.typeId());
            boolean out = s.active() != null && s.active().drone() == d;
            lang().send(p, "drone.info-line", "type", type == null ? d.typeId() : drones.typeName(type),
                    "level", d.level(), "health", (long) Math.ceil(d.health(drones.maxHealth(s, d))),
                    "max", (long) drones.maxHealth(s, d), "ammo", d.ammo().total(), "capacity", drones.capacity(s, d),
                    "state", lang().get(out ? "drone.state-out" : d.unlocked() ? "drone.state-ready" : "drone.state-locked"));
        }
    }

    private void admin(CommandSender sender, String sub, String[] rest) {
        if (!sender.hasPermission(PERM_UNLOCK)) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        if (rest.length < 2) {
            lang().send(sender, "drone.usage." + sub, "label", "ir");
            return;
        }
        Player target = drones.platform().player(rest[0]);
        if (target == null) {
            lang().send(sender, "drone.target-offline", "player", rest[0]);
            return;
        }
        DronesCore.Answer a = sub.equals("unlock") ? drones.unlock(target, rest[1]) : drones.lock(target, rest[1]);
        lang().send(sender, "drone." + a.key(), a.placeholders());
    }

    private void controller(CommandSender sender, String[] rest) {
        if (!sender.hasPermission(PERM_CONTROLLER)) {
            lang().send(sender, "drone.no-permission", "type", "");
            return;
        }
        Player target = rest.length > 0 ? drones.platform().player(rest[0]) : sender instanceof Player p ? p : null;
        if (target == null) {
            lang().send(sender, "drone.target-offline", "player", rest.length > 0 ? rest[0] : "?");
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
            return SUBCOMMANDS.stream().filter(c -> c.startsWith(prefix)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        switch (sub) {
            case "activate", "load", "unload" -> {
                if (args.length == 2) {
                    out.addAll(drones.types().keySet());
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
            case "trust", "untrust", "controller" -> {
                if (args.length == 2) {
                    drones.platform().onlinePlayers().forEach(p -> out.add(p.getName()));
                }
            }
            default -> { }
        }
        return out.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(last)).toList();
    }

    /** For tests: a player's friends. */
    static Map<UUID, String> friendsOf(DronesCore drones, UUID p) {
        PlayerDrones s = drones.player(p);
        return s == null ? Map.of() : s.friends();
    }
}
