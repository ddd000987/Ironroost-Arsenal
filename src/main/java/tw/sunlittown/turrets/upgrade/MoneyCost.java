package tw.sunlittown.turrets.upgrade;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.money.Purse;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Money as a price: {@code money: 1000} under a level's {@code cost:}. Paid with vouchers and money ({@link Purse}).
 * When neither can be used on this server, the price can't be paid and the menu says why.
 * Money is always taken last, after the items, so a money refund is almost never needed.
 */
public final class MoneyCost implements Cost {

    /** The kind that reads {@code money:}. */
    public static CostKind kind(Purse purse, Supplier<MoneyConfig> config) {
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
                return new MoneyCost(purse, config, amount);
            }
        };
    }

    private final Purse purse;
    private final Supplier<MoneyConfig> config;
    private final double written;
    /** What {@link #pay} took from each player, until the upgrade went through or it was given back. */
    private final Map<UUID, Purse.Paid> taken = new ConcurrentHashMap<>();

    MoneyCost(Purse purse, Supplier<MoneyConfig> config, double written) {
        this.purse = purse;
        this.config = config;
        this.written = written;
    }

    /** The amount asked for (after rounding). */
    public double amount() {
        return config.get().round(written);
    }

    /** This price with {@code percent} taken off (0 to 100). */
    public MoneyCost discounted(double percent) {
        return new MoneyCost(purse, config, amount() * (100 - percent) / 100);
    }

    /** What {@link #pay} took from this player and hasn't been settled or given back yet. */
    Purse.Paid taken(Player p) {
        return taken.getOrDefault(p.getUniqueId(), Purse.Paid.NOTHING);
    }

    @Override
    public boolean available() {
        return purse.active();
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public boolean canPay(Player p) {
        return purse.has(p, amount());
    }

    @Override
    public boolean pay(Player p) {
        Purse.Paid paid = purse.take(p, amount());
        if (!paid.ok()) {
            return false;
        }
        taken.put(p.getUniqueId(), paid);
        return true;
    }

    @Override
    public void settled(Player p) {
        Purse.Paid paid = taken.remove(p.getUniqueId());
        if (paid != null) {
            purse.collect(paid);
        }
    }

    @Override
    public void refund(Player p) {
        Purse.Paid paid = taken.remove(p.getUniqueId());
        if (paid != null) {
            purse.giveBack(p, paid, null);
        }
    }

    @Override
    public List<Component> describe(Player p, Lang lang) {
        double amount = amount();
        Object shown = purse.price(p, amount);
        if (!purse.active()) {
            return List.of(Lang.noItalic(lang.get(config.get().enabled() ? "upgrade.cost-money-unavailable" : "upgrade.cost-money-off",
                    "amount", shown)));
        }
        return List.of(Lang.noItalic(lang.get(purse.has(p, amount) ? "upgrade.cost-money-ok" : "upgrade.cost-money-missing",
                "amount", shown, "have", purse.owned(p))));
    }
}
