package tw.sunlittown.ironroost.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.turrets.command.TurretCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /ironroost (alias /ir): the one command. {@code /ir turret ...} runs the turret commands, {@code /ir reload}
 * reloads everything and {@code /ir help} lists what the sender may use. Drone commands join in a later milestone.
 */
public final class IronroostCommand implements TabExecutor {

    public static final List<String> SUBCOMMANDS = List.of("help", "turret", "reload");
    static final String RELOAD_PERMISSION = "ironroost.turret.command.reload";

    private final IronroostCore core;
    private final TurretCommand turret;

    public IronroostCommand(IronroostCore core, TurretCommand turret) {
        this.core = core;
        this.turret = turret;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> help(sender, label);
            case "turret", "turrets" -> turret.onCommand(sender, command, label + " turret", rest(args));
            case "reload" -> turret.onCommand(sender, command, label + " turret", new String[] {"reload"});
            default -> core.turrets().lang().send(sender, "command.unknown", "label", label);
        }
        return true;
    }

    private void help(CommandSender s, String label) {
        var lang = core.turrets().lang();
        lang.send(s, "root-help.header");
        s.sendMessage(lang.get("root-help.help", "label", label));
        s.sendMessage(lang.get("root-help.turret", "label", label));
        if (s.hasPermission(RELOAD_PERMISSION)) {
            s.sendMessage(lang.get("root-help.reload", "label", label));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] args) {
        if (args.length <= 1) {
            String typed = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.equals("reload") && !s.hasPermission(RELOAD_PERMISSION)) {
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
        return List.of();
    }

    private static String[] rest(String[] args) {
        return args.length <= 1 ? new String[0] : Arrays.copyOfRange(args, 1, args.length);
    }
}
