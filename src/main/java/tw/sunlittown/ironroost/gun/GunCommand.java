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
 * {@code list} in G01; later phases add {@code ammo}, {@code shop} and {@code pack}.
 */
public final class GunCommand {

    public static final List<String> SUBCOMMANDS = List.of("help", "give", "list");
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
            case "list" -> list(sender);
            default -> help(sender, label);
        }
        return true;
    }

    private void help(CommandSender s, String label) {
        lang().send(s, "gun.help.header");
        if (s.hasPermission(GunsCore.PERM_LIST)) {
            s.sendMessage(lang().get("gun.help.list", "label", label));
        }
        if (s.hasPermission(GunsCore.PERM_GIVE)) {
            s.sendMessage(lang().get("gun.help.give", "label", label));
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
        if (args.length <= 1) {
            String typed = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.equals("give") && !s.hasPermission(GunsCore.PERM_GIVE) || sub.equals("list") && !s.hasPermission(GunsCore.PERM_LIST)) {
                    continue;
                }
                if (sub.startsWith(typed)) {
                    out.add(sub);
                }
            }
            return out;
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
