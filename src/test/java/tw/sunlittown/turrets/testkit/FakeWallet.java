package tw.sunlittown.turrets.testkit;

import org.bukkit.entity.Player;
import tw.sunlittown.turrets.platform.Wallet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A stand-in economy with a fixed total (like an economy plugin with a server treasury): money taken goes back to the treasury and
 * money given comes out of it, and fractions are taken rounded up.
 */
public final class FakeWallet implements Wallet {

    public boolean active = true;
    /** When set, asking whether there's an economy throws it (a broken economy plugin). */
    public RuntimeException failActive;
    /** Takes and gives fail (as if the economy refused) while these are true. */
    public boolean failTakes, failGives;
    public boolean integerOnly = true;
    /** With {@link #integerOnly}, fractions are taken rounded down instead of up (an economy that rounds in the payer's favour). */
    public boolean roundsDown;
    public final Map<UUID, Double> balances = new HashMap<>();
    public double treasury = 1_000_000;
    public final List<String> log = new ArrayList<>();

    public void set(Player p, double amount) {
        balances.put(p.getUniqueId(), amount);
    }

    /** Treasury plus every balance: must never change. */
    public double total() {
        return treasury + balances.values().stream().mapToDouble(Double::doubleValue).sum()
                + accounts.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    public boolean active() {
        if (failActive != null) {
            throw failActive;
        }
        return active;
    }
    public String name() { return active ? "FakeEconomy" : ""; }
    public double balance(Player p) { return active ? balances.getOrDefault(p.getUniqueId(), 0.0) : 0; }
    public boolean has(Player p, double amount) { return active && balance(p) >= amount; }

    public Result take(Player p, double amount) {
        if (!active || failTakes) {
            return Result.failed("refused");
        }
        double a = integerOnly ? (roundsDown ? Math.floor(amount) : Math.ceil(amount)) : amount;
        if (balance(p) < a) {
            return Result.failed("insufficient");
        }
        balances.merge(p.getUniqueId(), -a, Double::sum);
        treasury += a;
        log.add("take " + p.getName() + " " + a);
        return new Result(true, a, "");
    }

    public Result give(Player p, double amount) {
        if (!active || failGives) {
            return Result.failed("treasury refused");
        }
        balances.merge(p.getUniqueId(), amount, Double::sum);
        treasury -= amount;
        log.add("give " + p.getName() + " " + amount);
        return new Result(true, amount, "");
    }

    /** Named accounts (money.income-account); an unknown name is refused while {@link #failDeposits} is set. */
    public final Map<String, Double> accounts = new HashMap<>();
    public boolean failDeposits;

    @Override
    public Result deposit(String account, double amount) {
        if (!active || failDeposits) {
            return Result.failed("no such account");
        }
        // the money comes out of the treasury, where take() put it, so total() stays the same
        accounts.merge(account, amount, Double::sum);
        treasury -= amount;
        log.add("deposit " + account + " " + amount);
        return new Result(true, amount, "");
    }

    public String format(double amount) {
        return Wallet.plain(amount) + " coins";
    }
}
