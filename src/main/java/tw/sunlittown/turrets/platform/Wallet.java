package tw.sunlittown.turrets.platform;

import org.bukkit.entity.Player;

/**
 * Players' money, through Vault. {@link VaultWallet} talks to the economy plugin Vault points to;
 * {@link #NONE} is used when there is none, and then every money price simply can't be paid.
 *
 * <p>Any economy plugin that Vault supports works. Whether money taken here disappears or goes into an
 * account (such as a server treasury) is up to that plugin.
 */
public interface Wallet {

    /** The outcome of taking or giving money: how much really moved, or why nothing did. */
    record Result(boolean ok, double amount, String error) {
        public static Result failed(String error) {
            return new Result(false, 0, error == null ? "" : error);
        }
    }

    /** True if an economy plugin is installed and answering. */
    boolean active();

    /** The economy plugin's name, for messages ("" if none). */
    String name();

    /** The player's money (0 if there's no economy or it can't tell). */
    double balance(Player p);

    /** True if the player has at least this much. */
    boolean has(Player p, double amount);

    /** Takes money from the player. */
    Result take(Player p, double amount);

    /** Gives money to the player (a refund). */
    Result give(Player p, double amount);

    /**
     * Puts money into an account by its name (a player's name, or an account the economy plugin keeps for the server,
     * such as a treasury): config.yml {@code money.income-account}. Not every economy plugin has such accounts.
     */
    default Result deposit(String account, double amount) {
        return Result.failed("not supported");
    }

    /** The amount written the way the economy plugin writes money (for example "1,000 coins"). */
    String format(double amount);

    Wallet NONE = new Wallet() {
        public boolean active() { return false; }
        public String name() { return ""; }
        public double balance(Player p) { return 0; }
        public boolean has(Player p, double amount) { return false; }
        public Result take(Player p, double amount) { return Result.failed("no economy"); }
        public Result give(Player p, double amount) { return Result.failed("no economy"); }
        public String format(double amount) { return plain(amount); }
    };

    /** A plain way to write an amount: no decimals when it's whole. */
    static String plain(double amount) {
        if (amount == Math.rint(amount) && Math.abs(amount) < 1e15) {
            return String.format(java.util.Locale.ROOT, "%,d", (long) amount);
        }
        return String.format(java.util.Locale.ROOT, "%,.2f", amount);
    }
}
