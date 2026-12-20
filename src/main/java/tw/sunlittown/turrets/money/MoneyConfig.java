package tw.sunlittown.turrets.money;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;

/**
 * config.yml {@code money:}: whether prices in money may be used at all, and how amounts are rounded.
 * Money goes through Vault to whatever economy plugin the server has. Money players pay goes into
 * {@code income-account} when one is set (a server treasury, for example), and is simply taken otherwise.
 */
public record MoneyConfig(boolean enabled, boolean wholeAmounts, String incomeAccount) {

    public static final MoneyConfig DEFAULT = new MoneyConfig(true, false, "");

    public MoneyConfig {
        incomeAccount = incomeAccount == null ? "" : incomeAccount.trim();
    }

    public static MoneyConfig read(YamlConfiguration c, List<String> problems) {
        ConfigurationSection m = c.getConfigurationSection("money");
        if (m == null) {
            return DEFAULT;
        }
        return new MoneyConfig(m.getBoolean("enabled", true), m.getBoolean("whole-amounts", false),
                m.getString("income-account", ""));
    }

    /** The amount actually asked for: rounded up to a whole number when whole-amounts is on. */
    public double round(double amount) {
        if (!Double.isFinite(amount) || amount <= 0) {
            return 0;
        }
        if (wholeAmounts) {
            return Math.ceil(amount - 1e-9);
        }
        return Math.ceil(amount * 100 - 1e-9) / 100.0;
    }
}
