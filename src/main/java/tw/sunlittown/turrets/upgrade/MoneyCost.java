package tw.sunlittown.turrets.upgrade;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.Wallet;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Money as a price: {@code money: 1000} under a level's {@code cost:}. Paid through Vault. When there's no
 * economy plugin (or {@code money.enabled: false}), the price can't be paid and the menu says why.
 * Money is always taken last, after the items, so a money refund is almost never needed.
 */
public final class MoneyCost implements Cost {

    /** The kind that reads {@code money:}. */
    public static CostKind kind(Platform platform, Supplier<MoneyConfig> config, Supplier<Lang> lang) {
        return new CostKind() {
            public String key() { return "money"; }
            public Cost read(ConfigurationSection cost, List<String> problems, String where) {
                if (!cost.isInt("money") && !cost.isDouble("money") && !cost.isLong("money")) {
                    problems.add(where + ".money: must be a number, for example money: 1000, skipped");
                    return null;
                }
                double amount = cost.getDouble("money");
                if (!Double.isFinite(amount) || amount <= 0) {
                    problems.add(where + ".money: must be above 0, skipped");
                    return null;
                }
                return new MoneyCost(platform, config, lang, amount);
            }
        };
    }

    private final Platform platform;
    private final Supplier<MoneyConfig> config;
    private final Supplier<Lang> lang;
    private final double written;
    /** What {@link #pay} took from each player, until the upgrade went through or it was given back. */
    private final Map<UUID, Double> taken = new ConcurrentHashMap<>();

    MoneyCost(Platform platform, Supplier<MoneyConfig> config, Supplier<Lang> lang, double written) {
        this.platform = platform;
        this.config = config;
        this.lang = lang;
        this.written = written;
    }

    /** The amount asked for (after rounding). */
    public double amount() {
        return config.get().round(written);
    }

    private Wallet wallet() {
        return platform.wallet();
    }

    @Override
    public boolean available() {
        return config.get().enabled() && wallet().active();
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public boolean canPay(Player p) {
        return available() && wallet().has(p, amount());
    }

    @Override
    public boolean pay(Player p) {
        if (!canPay(p)) {
            return false;
        }
        Wallet.Result r = wallet().take(p, amount());
        if (!r.ok()) {
            return false;
        }
        taken.put(p.getUniqueId(), r.amount());
        return true;
    }

    @Override
    public void settled(Player p) {
        Double amount = taken.remove(p.getUniqueId());
        if (amount != null) {
            collect(platform, config.get(), amount);
        }
    }

    /**
     * Money a player paid for good goes into {@code money.income-account} when one is set. If the economy refuses,
     * the money stays taken (the player paid) and a line is left for the admins.
     */
    public static void collect(Platform platform, MoneyConfig config, double amount) {
        if (config == null || config.incomeAccount().isEmpty() || !(amount > 0)) {
            return;
        }
        Wallet.Result r = platform.wallet().deposit(config.incomeAccount(), amount);
        if (!r.ok()) {
            platform.logger().warning("Putting " + platform.wallet().format(amount) + " into the income account '"
                    + config.incomeAccount() + "' failed: " + r.error() + ". Check money.income-account in config.yml.");
        }
    }

    @Override
    public void refund(Player p) {
        Double amount = taken.remove(p.getUniqueId());
        if (amount == null || amount <= 0) {
            return;
        }
        giveBack(platform, lang.get(), p, amount);
    }

    /** Gives money back; if the economy won't take it, tells the player and leaves a line for the admins. */
    public static boolean giveBack(Platform platform, Lang lang, Player p, double amount) {
        Wallet.Result r = platform.wallet().give(p, amount);
        if (r.ok()) {
            return true;
        }
        String shown = platform.wallet().format(amount);
        platform.logger().severe("Refunding " + shown + " to " + p.getName() + " (" + p.getUniqueId() + ")"
                + " failed: " + r.error() + ". Please give it to this player by hand.");
        lang.send(p, "money.refund-failed", "amount", shown);
        return false;
    }

    @Override
    public List<Component> describe(Player p, Lang lang) {
        double amount = amount();
        String shown = wallet().format(amount);
        if (!config.get().enabled()) {
            return List.of(Lang.noItalic(lang.get("upgrade.cost-money-off", "amount", shown)));
        }
        if (!wallet().active()) {
            return List.of(Lang.noItalic(lang.get("upgrade.cost-money-unavailable", "amount", shown)));
        }
        double have = wallet().balance(p);
        boolean enough = wallet().has(p, amount);
        return List.of(Lang.noItalic(lang.get(enough ? "upgrade.cost-money-ok" : "upgrade.cost-money-missing",
                "amount", shown, "have", wallet().format(have))));
    }
}
