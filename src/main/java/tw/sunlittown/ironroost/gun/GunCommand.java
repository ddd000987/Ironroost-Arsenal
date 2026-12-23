package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.config.Lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * {@code /ir gun ...} (plan 7.1), replacing WeaponMechanics' {@code /wm}: {@code give <player> <gun> [amount]} and
 * {@code list} in G01, {@code pack} in G04R; {@code shop}, {@code repair} and {@code ammo <player> <ammo> [amount]} in G06.
 */
public final class GunCommand {

    public static final List<String> SUBCOMMANDS = List.of("help", "give", "ammo", "list", "shop", "repair", "pack");
    public static final String PERM_PACK = "ironroost.gun.command.pack";
    public static final String PERM_GIVE_AMMO = "ironroost.gun.command.giveammo";
    /** The most ammo items one {@code /ir gun ammo} gives. */
    public static final int MAX_GIVE_AMMO = 6400;
    public static final int MAX_GIVE = 64;

    private final GunsCore guns;

    public GunCommand(GunsCore guns) {
        this.guns = guns;
    }

    private Lang lang() {
        return guns.lang();
    }

    /** {@code label} is how the player typed the command so far, e.g. "ir gun". */
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        String[] rest = args.length <= 1 ? new String[0] : Arrays.copyOfRange(args, 1, args.length);
        switch (sub) {
            case "give" -> give(sender, label, rest);
            case "ammo" -> giveAmmo(sender, label, rest);
            case "list" -> list(sender);
            case "shop" -> shop(sender);
            case "repair" -> repair(sender);
            case "pack" -> pack(sender, label, rest);
            case "help" -> help(sender, label);
            default -> lang().send(sender, "command.unknown", "label", label);
        }
        return true;
    }

    /** True if any gun command or the shop is for this sender: {@code /ir help} and tab completion show {@code gun} by it. */
    public static boolean anyAllowed(CommandSender s) {
        return s.hasPermission(GunsCore.PERM_USE) || s.hasPermission(GunsCore.PERM_LIST) || s.hasPermission(GunsCore.PERM_GIVE)
                || s.hasPermission(PERM_GIVE_AMMO) || s.hasPermission(PERM_PACK) || s.hasPermission(GunShop.PERM_SHOP)
                || s.hasPermission(GunRepair.PERM_REPAIR);
    }

    private static boolean mayUseManualPack(CommandSender s) {
        return s instanceof Player && (s.hasPermission(GunsCore.PERM_USE) || s.hasPermission(PERM_PACK));
    }

    private void help(CommandSender s, String label) {
        lang().send(s, "gun.help.header");
        if (s.hasPermission(GunsCore.PERM_LIST)) {
            s.sendMessage(lang().get("gun.help.list", "label", label));
        }
        if (s.hasPermission(GunShop.PERM_SHOP)) {
            s.sendMessage(lang().get("gun.help.shop", "label", label));
        }
        if (s.hasPermission(GunRepair.PERM_REPAIR)) {
            s.sendMessage(lang().get("gun.help.repair", "label", label));
        }
        if (s.hasPermission(GunsCore.PERM_GIVE)) {
            s.sendMessage(lang().get("gun.help.give", "label", label));
        }
        if (s.hasPermission(PERM_GIVE_AMMO)) {
            s.sendMessage(lang().get("gun.help.ammo", "label", label));
        }
        if (s.hasPermission(PERM_PACK)) {
            s.sendMessage(lang().get("gun.help.pack", "label", label));
        }
        if (mayUseManualPack(s) && guns.pack().manualAllowed()) {
            s.sendMessage(lang().get("gun.help.pack-manual", "label", label));
        }
    }

    /** {@code /ir gun pack [status|rebuild|manual <on|off>]} (plan 6.6; P05/P06 manual routing). */
    private void pack(CommandSender s, String label, String[] args) {
        String sub = args.length == 0 ? (s.hasPermission(PERM_PACK) ? "status" : "") : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("manual")) {
            packManual(s, label, args);
            return;
        }
        if (!s.hasPermission(PERM_PACK)) {
            if (sub.isEmpty() && mayUseManualPack(s) && guns.pack().manualAllowed()) {
                lang().send(s, "gun.pack.manual.usage", "label", label);
            } else {
                lang().send(s, "command.no-permission");
            }
            return;
        }
        var pack = guns.pack();
        switch (sub) {
            case "status" -> {
                var r = pack.report();
                if (!r.enabled()) {
                    lang().send(s, "gun.pack.switched-off");
                    return;
                }
                lang().send(s, "gun.pack.status.header");
                s.sendMessage(lang().get("gun.pack.status.file", "file", "plugins/Ironroost/" + tw.sunlittown.ironroost.gun.pack.GunPackService.FOLDER
                        + "/" + tw.sunlittown.ironroost.gun.pack.PackBuilder.ZIP_NAME, "size", r.bytes() / 1024 + 1,
                        "models", r.models()));
                s.sendMessage(lang().get("gun.pack.status.sha1", "sha1", r.sha1() == null ? "-" : r.sha1()));
                s.sendMessage(lang().get("gun.pack.status.delivery", "delivery", lang().get("gun.pack.delivery." + r.delivery().key())));
                switch (r.delivery()) {
                    case NONE -> s.sendMessage(lang().get("gun.pack.status.none-hint"));
                    case URL -> s.sendMessage(lang().get("gun.pack.status.url", "url", r.address() == null || r.address().isEmpty() ? "-" : r.address()));
                    case SELF_HOST -> {
                        if (r.serving()) {
                            s.sendMessage(lang().get("gun.pack.status.serving", "port", pack.servingPort(),
                                    "address", r.address() == null ? lang().get("gun.pack.status.joined-address") : Component.text(r.address())));
                        } else {
                            s.sendMessage(lang().get("gun.pack.status.not-serving", "problem", r.serverProblem() == null ? "-" : r.serverProblem()));
                        }
                    }
                }
                if (r.players().isEmpty()) {
                    s.sendMessage(lang().get("gun.pack.status.no-players"));
                }
                int failed = 0;
                for (var e : r.players().entrySet()) {
                    s.sendMessage(lang().get("gun.pack.status.player", "player", e.getKey(), "state", lang().get(e.getValue().langKey())));
                    if (e.getValue() == tw.sunlittown.ironroost.gun.pack.PackState.FAILED) {
                        failed++;
                    }
                }
                if (failed > 0 && r.delivery() == tw.sunlittown.ironroost.gun.pack.Delivery.URL) {
                    s.sendMessage(lang().get("gun.pack.status.url-mismatch"));
                }
            }
            case "rebuild" -> {
                var r = pack.rebuild();
                if (!r.enabled()) {
                    lang().send(s, "gun.pack.switched-off");
                    return;
                }
                for (String w : r.warnings()) {
                    s.sendMessage(Component.text(w));
                }
                if (r.changed()) {
                    lang().send(s, "gun.pack.rebuilt", "sha1", pack.built().sha1Hex(), "count", r.resent());
                } else {
                    lang().send(s, "gun.pack.unchanged");
                }
            }
            default -> lang().send(s, "gun.pack.usage", "label", label);
        }
    }

    /** {@code /ir gun pack manual <on|off>}: self-only per-session declaration when {@code delivery: none}. */
    private void packManual(CommandSender s, String label, String[] args) {
        if (!(s instanceof Player p)) {
            lang().send(s, "command.players-only");
            return;
        }
        if (!s.hasPermission(GunsCore.PERM_USE) && !s.hasPermission(PERM_PACK)) {
            lang().send(s, "command.no-permission");
            return;
        }
        var pack = guns.pack();
        if (!pack.settings().enabled()) {
            lang().send(s, "gun.pack.switched-off");
            return;
        }
        if (pack.settings().delivery() != tw.sunlittown.ironroost.gun.pack.Delivery.NONE) {
            lang().send(s, "gun.pack.manual.delivery-not-none");
            return;
        }
        if (args.length != 2) {
            lang().send(s, "gun.pack.manual.usage", "label", label);
            return;
        }
        String value = args[1].toLowerCase(Locale.ROOT);
        if (value.equals("on")) {
            pack.setManualLoaded(p.getUniqueId(), true);
            lang().send(s, "gun.pack.manual.on");
        } else if (value.equals("off")) {
            pack.setManualLoaded(p.getUniqueId(), false);
            lang().send(s, "gun.pack.manual.off");
        } else {
            lang().send(s, "gun.pack.manual.usage", "label", label);
        }
    }

    /** {@code /ir gun shop}: the gun shop menu (G06). */
    private void shop(CommandSender s) {
        if (!(s instanceof Player p)) {
            lang().send(s, "command.players-only");
            return;
        }
        if (!s.hasPermission(GunShop.PERM_SHOP)) {
            lang().send(s, "command.no-permission");
            return;
        }
        if (!guns.settings().enabled()) {
            lang().send(s, "gun.disabled");
            return;
        }
        guns.menus().openShop(p);
    }

    /** {@code /ir gun repair}: repairs the gun in hand (G06). */
    private void repair(CommandSender s) {
        if (!(s instanceof Player p)) {
            lang().send(s, "command.players-only");
            return;
        }
        guns.repair().tell(p, guns.repair().repairInHand(p));
    }

    /** {@code /ir gun ammo <player> <ammo> [amount]}: gives ammo items (G06; the same items turrets and drones take). */
    private void giveAmmo(CommandSender s, String label, String[] args) {
        if (!s.hasPermission(PERM_GIVE_AMMO)) {
            lang().send(s, "command.no-permission");
            return;
        }
        if (args.length < 2 || args.length > 3) {
            lang().send(s, "gun.ammo.usage", "label", label);
            return;
        }
        Player target = guns.platform().player(args[0]);
        if (target == null) {
            lang().send(s, "gun.player-offline", "player", args[0]);
            return;
        }
        var kind = guns.turrets().ammo().catalog().get(args[1].toLowerCase(Locale.ROOT));
        if (kind == null) {
            lang().send(s, "gun.ammo.unknown", "ammo", args[1],
                    "kinds", String.join(", ", guns.turrets().ammo().catalog().items().keySet()));
            return;
        }
        int amount = 1;
        if (args.length == 3) {
            try {
                amount = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                amount = -1;
            }
            if (amount < 1 || amount > MAX_GIVE_AMMO) {
                lang().send(s, "gun.give.bad-amount", "amount", args[2], "max", MAX_GIVE_AMMO);
                return;
            }
        }
        guns.reloading().pouch().give(target, kind, amount);
        Component name = guns.shop().ammoName(kind);
        lang().send(s, "gun.ammo.given", "amount", amount, "ammo", name, "player", target.getName());
        if (target != s) {
            lang().send(target, "gun.ammo.received", "amount", amount, "ammo", name);
        }
    }

    private void list(CommandSender s) {
        if (!s.hasPermission(GunsCore.PERM_LIST)) {
            lang().send(s, "command.no-permission");
            return;
        }
        var types = guns.registry().types();
        if (types.isEmpty()) {
            lang().send(s, "gun.list.none");
            return;
        }
        lang().send(s, "gun.list.header", "count", types.size());
        for (GunType t : types) {
            String state = s instanceof Player p && !guns.mayUse(p, t) ? "gun.list.locked" : "gun.list.open";
            s.sendMessage(lang().get("gun.list.line", "id", t.id(), "name", guns.name(t), "magazine", t.reload().magazine(),
                    "ammo", t.reload().needsAmmo() ? String.join(", ", t.reload().ammo()) : "-", "state", lang().get(state)));
        }
    }

    private void give(CommandSender s, String label, String[] args) {
        if (!s.hasPermission(GunsCore.PERM_GIVE)) {
            lang().send(s, "command.no-permission");
            return;
        }
        if (!guns.settings().enabled()) {
            lang().send(s, "gun.disabled");
            return;
        }
        if (args.length < 2 || args.length > 3) {
            lang().send(s, "gun.give.usage", "label", label);
            return;
        }
        Player target = guns.platform().player(args[0]);
        if (target == null) {
            lang().send(s, "gun.player-offline", "player", args[0]);
            return;
        }
        GunType type = guns.registry().get(args[1]);
        if (type == null) {
            lang().send(s, "gun.unknown", "gun", args[1], "guns", GunTypeLoader.ids(guns.registry().all()));
            return;
        }
        int amount = 1;
        if (args.length == 3) {
            try {
                amount = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                amount = -1;
            }
            if (amount < 1 || amount > MAX_GIVE) {
                lang().send(s, "gun.give.bad-amount", "amount", args[2], "max", MAX_GIVE);
                return;
            }
        }
        for (int i = 0; i < amount; i++) {
            ItemStack item = guns.newItem(type); // each gun is its own item with its own id and magazine
            if (item == null) {
                lang().send(s, "gun.give.failed");
                return;
            }
            guns.port().give(target, item);
        }
        Component name = guns.name(type);
        lang().send(s, "gun.give.given", "amount", amount, "gun", name, "player", target.getName());
        if (target != s) {
            lang().send(target, "gun.give.received", "amount", amount, "gun", name);
        }
    }

    public List<String> onTabComplete(CommandSender s, String[] args) {
        boolean packAdmin = s.hasPermission(PERM_PACK);
        boolean packManual = mayUseManualPack(s) && guns.pack().manualAllowed();
        if (args.length <= 1) {
            String typed = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.equals("give") && !s.hasPermission(GunsCore.PERM_GIVE) || sub.equals("list") && !s.hasPermission(GunsCore.PERM_LIST)
                        || sub.equals("pack") && !(packAdmin || packManual) || sub.equals("ammo") && !s.hasPermission(PERM_GIVE_AMMO)
                        || sub.equals("shop") && !s.hasPermission(GunShop.PERM_SHOP)
                        || sub.equals("repair") && !s.hasPermission(GunRepair.PERM_REPAIR)) {
                    continue;
                }
                if (sub.startsWith(typed)) {
                    out.add(sub);
                }
            }
            return out;
        }
        if (args[0].equalsIgnoreCase("pack") && (packAdmin || packManual)) {
            if (args.length == 2) {
                String typed = args[1].toLowerCase(Locale.ROOT);
                List<String> subs = new ArrayList<>();
                if (packAdmin) {
                    subs.add("status");
                    subs.add("rebuild");
                }
                if (packManual) {
                    subs.add("manual");
                }
                return subs.stream().filter(x -> x.startsWith(typed)).toList();
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("manual") && packManual) {
                String typed = args[2].toLowerCase(Locale.ROOT);
                return List.of("on", "off").stream().filter(x -> x.startsWith(typed)).toList();
            }
            return List.of();
        }
        if (args[0].equalsIgnoreCase("ammo") && s.hasPermission(PERM_GIVE_AMMO)) {
            String last = args[args.length - 1].toLowerCase(Locale.ROOT);
            return switch (args.length) {
                case 2 -> guns.platform().onlinePlayers().stream().map(Player::getName)
                        .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(last)).toList();
                case 3 -> guns.turrets().ammo().catalog().items().keySet().stream().filter(id -> id.startsWith(last)).toList();
                case 4 -> List.of("1", "32", "64").stream().filter(n -> n.startsWith(last)).toList();
                default -> List.of();
            };
        }
        if (!args[0].equalsIgnoreCase("give") || !s.hasPermission(GunsCore.PERM_GIVE)) {
            return List.of();
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        return switch (args.length) {
            case 2 -> guns.platform().onlinePlayers().stream().map(Player::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(last)).toList();
            case 3 -> guns.registry().all().keySet().stream().filter(id -> id.startsWith(last)).toList();
            case 4 -> List.of("1", "16", "64").stream().filter(n -> n.startsWith(last)).toList();
            default -> List.of();
        };
    }
}
