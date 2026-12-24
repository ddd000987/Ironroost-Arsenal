package tw.sunlittown.ironroost.command;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * config.yml {@code command-aliases} (plan 7.1): shortcuts such as /st or /bd for /ars turret and /ars drone. Off by
 * default. They are only shortcuts (the arguments are those of /ars turret or /ars drone), registered once at start
 * and never taking a name another plugin already uses: such a name is skipped with a warning.
 */
public final class CommandAliases {

    /** The defaults: alias → the /ars subcommand it stands for. */
    public static final Map<String, List<String>> DEFAULTS = Map.of(
            "turret", List.of("st", "turret", "turrets"),
            "drone", List.of("bd", "drones"));

    private CommandAliases() {
    }

    /**
     * Which aliases to register: alias → {@code turret} or {@code drone}. {@code taken} says whether a command name is
     * already used on the server (by another plugin or the server itself); those are reported in {@code warnings}.
     */
    public static Map<String, String> plan(ConfigurationSection c, Predicate<String> taken, List<String> warnings) {
        Map<String, String> out = new LinkedHashMap<>();
        if (c == null || !c.getBoolean("enabled", false)) {
            return out;
        }
        for (String sub : List.of("turret", "drone")) {
            List<String> names = c.isList(sub) ? c.getStringList(sub) : DEFAULTS.get(sub);
            for (String raw : names) {
                String name = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
                if (name.startsWith("/")) {
                    name = name.substring(1);
                }
                if (!name.matches("[a-z0-9_-]{1,32}")) {
                    warnings.add("config.yml command-aliases." + sub + ": '" + raw + "' is not a command name; skipped");
                    continue;
                }
                if (name.equals("ars") || name.equals("arsenal") || out.containsKey(name)
                        || name.equals("drone") && sub.equals("drone")) { // plugin.yml already has /drone
                    continue;
                }
                if (taken.test(name)) {
                    warnings.add("config.yml command-aliases: /" + name + " is already a command of another plugin or the server;"
                            + " it stays theirs (use /ars " + sub + ")");
                    continue;
                }
                out.put(name, sub);
            }
        }
        return out;
    }

    /**
     * Every command name and alias that other plugins declare in their plugin.yml, in lower case. The command map alone
     * isn't enough: plugins enabled after Ironroost-Arsenal register their commands later, and would lose a name taken first.
     */
    public static java.util.Set<String> declaredByOthers(java.util.Collection<org.bukkit.plugin.PluginDescriptionFile> plugins,
                                                         String self) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (org.bukkit.plugin.PluginDescriptionFile d : plugins) {
            if (d == null || d.getName().equalsIgnoreCase(self) || d.getCommands() == null) {
                continue;
            }
            for (Map.Entry<String, Map<String, Object>> c : d.getCommands().entrySet()) {
                out.add(c.getKey().toLowerCase(Locale.ROOT));
                Object aliases = c.getValue() == null ? null : c.getValue().get("aliases");
                if (aliases instanceof Iterable<?> list) {
                    for (Object a : list) {
                        out.add(String.valueOf(a).toLowerCase(Locale.ROOT));
                    }
                } else if (aliases != null) {
                    out.add(aliases.toString().toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    /** The arguments of /ars for an alias's own arguments: {@code /bd park} → {@code drone park}. */
    public static String[] expand(String sub, String[] args) {
        List<String> out = new ArrayList<>();
        out.add(sub);
        out.addAll(List.of(args));
        return out.toArray(String[]::new);
    }
}
