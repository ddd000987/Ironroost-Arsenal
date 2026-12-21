package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Reads values from one {@code guns/<id>.yml} file and reports what is wrong in the usual format
 * ({@code guns/rifle.yml shoot.mode: 'fast' is not a fire mode; ...}). A wrong value is a warning and a safe default
 * is used; {@link #error} is for what makes the file unusable as written (the reload is then refused).
 * Every section reader ({@link GunTypeLoader}, {@link GunPart}) uses it, so all gun files report the same way.
 */
public final class GunReader {

    private final String file;
    private final ConfigurationSection root;
    private final List<String> problems;

    public GunReader(String file, ConfigurationSection root, List<String> problems) {
        this.file = file;
        this.root = root;
        this.problems = problems;
    }

    /** The file's path in the plugin folder ({@code guns/rifle.yml}). */
    public String file() {
        return file;
    }

    /** The whole file. */
    public ConfigurationSection root() {
        return root;
    }

    /** The value at {@code path} as the file has it, or null. */
    public Object value(String path) {
        return root.get(path);
    }

    public boolean has(String path) {
        return root.contains(path, true);
    }

    /** A warning: the value at {@code path} is wrong and what is used instead. */
    public void warn(String path, Object value, String fix) {
        problems.add(ConfigProblems.format(file, path, value, fix));
    }

    /** An error: the file can't be used as written, so the start or reload is refused. */
    public void error(String path, Object value, String fix) {
        ConfigProblems.error(problems, ConfigProblems.format(file, path, value, fix));
    }

    public String string(String path, String def) {
        Object v = root.get(path);
        if (v == null) {
            return def;
        }
        if (v instanceof ConfigurationSection || v instanceof List<?>) {
            warn(path, null, "must be a text; using '" + def + "'");
            return def;
        }
        return String.valueOf(v);
    }

    public boolean bool(String path, boolean def) {
        Object v = root.get(path);
        if (v == null) {
            return def;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        warn(path, v, "must be true or false; using " + def);
        return def;
    }

    /** A whole number at least {@code min}; anything else is a warning and {@code def}. */
    public int integer(String path, int def, int min, int max) {
        Object v = root.get(path);
        if (v == null) {
            return def;
        }
        if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
            long l = n.longValue();
            if (l >= min && l <= max) {
                return (int) l;
            }
        }
        warn(path, v, "must be a whole number from " + min + " to " + max + "; using " + def);
        return def;
    }

    /** A number from {@code min} to {@code max}; anything else is a warning and {@code def}. */
    public double number(String path, double def, double min, double max) {
        Object v = root.get(path);
        if (v == null) {
            return def;
        }
        if (v instanceof Number n && n.doubleValue() >= min && n.doubleValue() <= max && Double.isFinite(n.doubleValue())) {
            return n.doubleValue();
        }
        warn(path, v, "must be a number from " + min + " to " + max + "; using " + def);
        return def;
    }

    /** A list of texts; a single text counts as a list of one. */
    public List<String> strings(String path) {
        Object v = root.get(path);
        if (v == null) {
            return List.of();
        }
        if (v instanceof List<?> l) {
            List<String> out = new ArrayList<>();
            for (Object o : l) {
                if (o != null && !(o instanceof ConfigurationSection)) {
                    out.add(String.valueOf(o));
                }
            }
            return out;
        }
        if (v instanceof ConfigurationSection) {
            warn(path, null, "must be a list; ignored");
            return List.of();
        }
        return List.of(String.valueOf(v));
    }

    /** A key binding ({@link GunTrigger#parse}); an unknown one is a warning and {@code def}. */
    public GunTrigger trigger(String path, GunTrigger def) {
        if (!has(path)) {
            return def;
        }
        String text = string(path, def.configName());
        GunTrigger t = GunTrigger.parse(text);
        if (t == null) {
            warn(path, text, "is not a key; use one of: " + String.join(", ", triggerNames()) + "; using " + def.configName());
            return def;
        }
        return t;
    }

    /** A list of situations ({@link GunSituation#parse}); unknown names are warnings and skipped. */
    public Set<GunSituation> situations(String path) {
        Set<GunSituation> out = EnumSet.noneOf(GunSituation.class);
        for (String s : strings(path)) {
            GunSituation g = GunSituation.parse(s);
            if (g == null) {
                List<String> names = new ArrayList<>();
                for (GunSituation x : GunSituation.values()) {
                    names.add(x.configName());
                }
                warn(path, s, "is not a situation; use any of: " + String.join(", ", names) + "; skipped");
            } else {
                out.add(g);
            }
        }
        return out;
    }

    /** {@code <section>.deny-when} and {@code <section>.only-when}. */
    public Circumstances circumstances(String section) {
        return new Circumstances(situations(section + ".deny-when"), situations(section + ".only-when"));
    }

    static List<String> triggerNames() {
        List<String> names = new ArrayList<>();
        for (GunTrigger t : GunTrigger.values()) {
            names.add(t.configName());
        }
        return names;
    }
}
