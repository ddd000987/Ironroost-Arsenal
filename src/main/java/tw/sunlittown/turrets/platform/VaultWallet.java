package tw.sunlittown.turrets.platform;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Talks to Vault's economy without linking against Vault: every call goes through reflection, so the plugin
 * loads and runs the same whether Vault is installed or not. The economy plugin behind Vault is looked up
 * on every call (it may start after this plugin, or be swapped by a reload); when there is none, money prices
 * can't be paid and the menus say so.
 *
 * <p>Uses these public Vault methods: Economy.isEnabled(), getName(), getBalance(OfflinePlayer),
 * has(OfflinePlayer, double), withdrawPlayer(OfflinePlayer, double), depositPlayer(OfflinePlayer, double),
 * format(double); EconomyResponse.transactionSuccess() and its fields amount and errorMessage.
 */
public final class VaultWallet implements Wallet {

    private static final String ECONOMY = "net.milkbowl.vault.economy.Economy";

    private final Logger logger;
    private Class<?> economyClass;
    private Method isEnabled, getName, getBalance, has, withdraw, deposit, depositAccount, format, success;
    private java.lang.reflect.Field amountField, errorField;
    private boolean broken;
    private boolean warnedMissing;

    private VaultWallet(Logger logger) {
        this.logger = logger;
    }

    /** The wallet for the installed Vault, or {@link Wallet#NONE} if Vault isn't there or doesn't fit. */
    public static Wallet find(Logger logger) {
        Plugin vault;
        try {
            vault = Bukkit.getPluginManager().getPlugin("Vault");
        } catch (RuntimeException e) {
            return NONE;
        }
        if (vault == null) {
            return NONE;
        }
        VaultWallet w = new VaultWallet(logger);
        try {
            ClassLoader cl = vault.getClass().getClassLoader();
            w.economyClass = Class.forName(ECONOMY, true, cl);
            Class<?> response = Class.forName("net.milkbowl.vault.economy.EconomyResponse", true, cl);
            w.isEnabled = w.economyClass.getMethod("isEnabled");
            w.getName = w.economyClass.getMethod("getName");
            w.getBalance = w.economyClass.getMethod("getBalance", OfflinePlayer.class);
            w.has = w.economyClass.getMethod("has", OfflinePlayer.class, double.class);
            w.withdraw = w.economyClass.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
            w.deposit = w.economyClass.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            w.format = w.economyClass.getMethod("format", double.class);
            // by account name: works for a player's name and for the economy plugin's own (non-player) accounts
            w.depositAccount = w.economyClass.getMethod("depositPlayer", String.class, double.class);
            w.success = response.getMethod("transactionSuccess");
            w.amountField = response.getField("amount");
            w.errorField = response.getField("errorMessage");
            return w;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.warning("Found Vault, but its version doesn't match; money features are off: " + e);
            return NONE;
        }
    }

    /** The economy plugin Vault points to now, or null. */
    private Object economy() {
        if (broken) {
            return null;
        }
        try {
            @SuppressWarnings({"unchecked", "rawtypes"})
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration((Class) economyClass);
            Object eco = rsp == null ? null : rsp.getProvider();
            if (eco == null || !Boolean.TRUE.equals(isEnabled.invoke(eco))) {
                if (!warnedMissing) {
                    warnedMissing = true;
                    logger.warning("Vault is installed but no economy plugin is available; money costs can't be paid for now.");
                }
                return null;
            }
            warnedMissing = false;
            return eco;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
            return null;
        }
    }

    private void fail(Throwable e) {
        Throwable cause = e instanceof InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : e;
        logger.warning("Error calling the economy plugin: " + cause);
    }

    @Override
    public boolean active() {
        return economy() != null;
    }

    @Override
    public String name() {
        Object eco = economy();
        if (eco == null) {
            return "";
        }
        try {
            return String.valueOf(getName.invoke(eco));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    @Override
    public double balance(Player p) {
        Object eco = economy();
        if (eco == null) {
            return 0;
        }
        try {
            return ((Number) getBalance.invoke(eco, p)).doubleValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            return 0;
        }
    }

    @Override
    public boolean has(Player p, double amount) {
        Object eco = economy();
        if (eco == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(has.invoke(eco, p, amount));
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            return false;
        }
    }

    @Override
    public Result take(Player p, double amount) {
        return move(withdraw, p, amount, "take");
    }

    @Override
    public Result give(Player p, double amount) {
        return move(deposit, p, amount, "give");
    }

    @Override
    public Result deposit(String account, double amount) {
        return move(depositAccount, account, amount, "deposit");
    }

    private Result move(Method m, Object p, double amount, String what) {
        Object eco = economy();
        if (eco == null) {
            return Result.failed("no economy");
        }
        String who = p instanceof Player pl ? pl.getName() : String.valueOf(p);
        Object response;
        try {
            response = m.invoke(eco, p, amount);
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            // the economy plugin broke in the middle: we can't tell whether money moved, so leave a trace
            logger.severe("The economy plugin failed to " + ("take".equals(what) ? "take " + amount + " from " + who
                    : "give".equals(what) ? "give back " + amount + " to " + who
                    : "put " + amount + " into the account " + who) + "; please check this balance.");
            return Result.failed(String.valueOf(e));
        }
        try {
            boolean ok = response != null && Boolean.TRUE.equals(success.invoke(response));
            if (!ok) {
                Object err = response == null ? null : errorField.get(response);
                return Result.failed(err == null ? "" : String.valueOf(err));
            }
            double moved = ((Number) amountField.get(response)).doubleValue();
            // some economies answer 0 for "the amount you asked"; then trust the asked amount
            return new Result(true, moved > 0 ? moved : amount, "");
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            logger.severe("Unexpected answer from the economy plugin (" + what + " " + who + " " + amount + "); please check this balance.");
            return new Result(true, amount, "");
        }
    }

    @Override
    public String format(double amount) {
        Object eco = economy();
        if (eco != null) {
            try {
                Object s = format.invoke(eco, amount);
                if (s != null) {
                    return String.valueOf(s);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
            }
        }
        return Wallet.plain(amount);
    }
}
