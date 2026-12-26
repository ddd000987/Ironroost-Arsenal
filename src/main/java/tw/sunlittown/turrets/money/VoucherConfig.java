package tw.sunlittown.turrets.money;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * config.yml {@code vouchers:}: whether arsenal vouchers pay prices written in money, and how much money one stands for.
 *
 * @param undecided {@code enabled: auto}, as in a new config.yml: off until {@link #decide} writes true or false there
 */
public record VoucherConfig(boolean enabled, boolean undecided, double worth) {

    private static final double DEFAULT_WORTH = 10;
    public static final VoucherConfig DEFAULT = new VoucherConfig(false, false, DEFAULT_WORTH);

    /** The word after {@code enabled:}, the first such key inside the top-level {@code vouchers:} section. */
    private static final Pattern UNDECIDED = Pattern.compile(
            "(?m)^(vouchers:[^\\n]*\\n(?:(?:[ \\t#][^\\n]*)?\\r?\\n)*?[ \\t]+enabled:[ \\t]*)([\"']?)auto\\2", Pattern.CASE_INSENSITIVE);

    public static VoucherConfig read(YamlConfiguration c, List<String> problems) {
        ConfigurationSection s = c.getConfigurationSection("vouchers");
        if (s == null) {
            return DEFAULT;
        }
        boolean auto = "auto".equalsIgnoreCase(s.getString("enabled", ""));
        if (!auto && !s.isBoolean("enabled")) {
            problems.add("config.yml vouchers.enabled: must be true, false or auto (vouchers are off meanwhile)");
        }
        double worth = s.getDouble("worth", 0);
        if (!Double.isFinite(worth) || worth < 0.01) {
            problems.add("config.yml vouchers.worth: must be a number of at least 0.01 (using " + DEFAULT_WORTH + ")");
            worth = DEFAULT_WORTH;
        }
        return new VoucherConfig(!auto && s.getBoolean("enabled", false), auto, worth);
    }

    /** These settings with the choice made. */
    VoucherConfig decided(boolean on) {
        return new VoucherConfig(on, false, worth);
    }

    /** The text of config.yml with {@code auto} replaced by the choice, or null if it isn't there. */
    static String decide(String config, boolean on) {
        Matcher m = UNDECIDED.matcher(config);
        return m.find() ? config.substring(0, m.start()) + m.group(1) + on + config.substring(m.end()) : null;
    }
}
