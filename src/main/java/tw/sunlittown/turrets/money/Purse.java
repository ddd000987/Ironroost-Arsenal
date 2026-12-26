package tw.sunlittown.turrets.money;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.platform.Wallet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

/**
 * What players pay prices in money with: the arsenal vouchers they carry first, then money through Vault
 * ({@link Wallet}). A voucher stands for {@code vouchers.worth} money. With both, vouchers cover the whole part of a
 * price and money the rest; when the money doesn't reach (or there is none on this server), a voucher more covers it
 * and no change is given. Main thread only.
 */
public final class Purse {

    private static final PlayerItems.ItemMatch VOUCHER = PlayerItems.ItemMatch.of(AmmoCatalog.VOUCHER);

    /** What was taken from a player, or what a price would take. */
    public record Paid(boolean ok, int vouchers, double money) {
        public static final Paid NOTHING = new Paid(true, 0, 0);
        static final Paid REFUSED = new Paid(false, 0, 0);

        public boolean any() {
            return vouchers > 0 || money > 0;
        }
    }

    private final Platform platform;
    private final AmmoService items;
    private final Supplier<MoneyConfig> money;
    private final Supplier<Lang> lang;
    private VoucherConfig vouchers = VoucherConfig.DEFAULT;
    /** True once every plugin had time to start: from then on it can be told whether there is an economy plugin. */
    private boolean started;

    public Purse(Platform platform, AmmoService items, Supplier<MoneyConfig> money, Supplier<Lang> lang) {
        this.platform = platform;
        this.items = items;
        this.money = money;
        this.lang = lang;
    }

    // ------------------------------------------------------------------ settings

    public void load(VoucherConfig config) {
        vouchers = config;
        if (started) {
            decide();
        }
    }

    /** Every plugin has started: {@code vouchers.enabled: auto} becomes true or false, for good. */
    public void serverStarted() {
        started = true;
        decide();
    }

    private void decide() {
        if (!vouchers.undecided()) {
            return;
        }
        boolean on = !platform.wallet().active();
        vouchers = vouchers.decided(on);
        String why = on ? "no economy plugin was found, so vouchers are on" : "there is an economy plugin, so vouchers are off";
        Path file = platform.dataFolder().resolve("config.yml");
        try {
            String text = VoucherConfig.decide(Files.readString(file, StandardCharsets.UTF_8), on);
            if (text == null) {
                platform.logger().warning("Set vouchers.enabled in config.yml to true or false: " + why + " until the next start.");
                return;
            }
            Files.writeString(file, text, StandardCharsets.UTF_8);
            platform.logger().info("config.yml vouchers.enabled is now " + on + ": " + why + ". Change it there at any time.");
        } catch (IOException e) {
            platform.logger().warning("config.yml vouchers.enabled could not be saved (" + e.getMessage() + "): " + why + " until the next start.");
        }
    }

    public boolean vouchersOn() {
        return vouchers.enabled();
    }

    /** False when nobody can pay a price in money on this server. */
    public boolean active() {
        return vouchers.enabled() || cash();
    }

    /** What stops everybody from paying a price in money, for the console, or null if nothing does. */
    public String problem() {
        if (active() || vouchers.undecided()) {
            return null;
        }
        return money.get().enabled()
                ? "No economy plugin found (needs Vault plus an economy plugin that works with Vault) and vouchers.enabled is false"
                : "config.yml money.enabled and vouchers.enabled are both false";
    }

    private boolean cash() {
        return money.get().enabled() && platform.wallet().active();
    }

    // ------------------------------------------------------------------ paying

    /** The vouchers a player carries (those in containers don't count). */
    int carried(Player p) {
        return p == null || !vouchers.enabled() ? 0 : platform.inventories().count(p, VOUCHER);
    }

    /** What the player's vouchers and money come to. */
    public double balance(Player p) {
        return carried(p) * vouchers.worth() + (cash() ? platform.wallet().balance(p) : 0);
    }

    /** How this player would pay a price; without a player, the price as it is written in a list. */
    private Paid split(Player p, double amount) {
        if (!vouchers.enabled() || !(amount > 0)) {
            return new Paid(true, 0, Math.max(0, amount));
        }
        double worth = vouchers.worth();
        int all = (int) Math.min(Integer.MAX_VALUE, Math.ceil(amount / worth - 1e-9));
        if (!cash()) {
            return new Paid(true, all, 0);
        }
        int carried = carried(p);
        int used = (int) Math.min(carried, Math.floor(amount / worth + 1e-9));
        double rest = used == 0 ? amount : money.get().round(amount - used * worth);
        return rest > 0 && carried >= all && !platform.wallet().has(p, rest) ? new Paid(true, all, 0) : new Paid(true, used, rest);
    }

    public boolean has(Player p, double amount) {
        if (!active()) {
            return false;
        }
        Paid price = split(p, amount);
        return (price.vouchers() == 0 || carried(p) >= price.vouchers())
                && (price.money() <= 0 || platform.wallet().has(p, price.money()));
    }

    /** Takes a price; not ok = nothing was taken. */
    public Paid take(Player p, double amount) {
        if (!has(p, amount)) {
            return Paid.REFUSED;
        }
        Paid price = split(p, amount);
        double paid = 0;
        if (price.money() > 0) {
            Wallet.Result r = platform.wallet().take(p, price.money());
            if (!r.ok()) {
                return Paid.REFUSED;
            }
            paid = r.amount();
        }
        int gone = price.vouchers() == 0 ? 0 : platform.inventories().take(p, VOUCHER, price.vouchers());
        if (gone < price.vouchers()) {
            giveBack(p, new Paid(true, gone, paid), null);
            return Paid.REFUSED;
        }
        return new Paid(true, gone, paid);
    }

    /**
     * What a player paid for good: its money goes into {@code money.income-account} when one is set. If the economy
     * refuses, the money stays taken (the player paid) and a line is left for the admins. Vouchers are used up.
     */
    public void collect(Paid paid) {
        collect(paid.money());
    }

    /** The same for money taken without vouchers. */
    public void collect(double amount) {
        String account = money.get().incomeAccount();
        if (account.isEmpty() || !(amount > 0)) {
            return;
        }
        Wallet.Result r = platform.wallet().deposit(account, amount);
        if (!r.ok()) {
            platform.logger().warning("Putting " + platform.wallet().format(amount) + " into the income account '"
                    + account + "' failed: " + r.error() + ". Check money.income-account in config.yml.");
        }
    }

    /**
     * Gives back the vouchers and the money that were taken. Vouchers that don't fit are dropped at {@code dropAt} (null =
     * where the player stands); if the economy won't take the money back, the player and the admins are told.
     */
    public void giveBack(Player p, Paid paid, BlockPos dropAt) {
        if (paid.vouchers() > 0) {
            items.handOver(p.getUniqueId(), AmmoCatalog.VOUCHER, paid.vouchers(), dropAt);
        }
        if (!(paid.money() > 0)) {
            return;
        }
        Wallet.Result r = platform.wallet().give(p, paid.money());
        if (!r.ok()) {
            String shown = platform.wallet().format(paid.money());
            platform.logger().severe("Refunding " + shown + " to " + p.getName() + " (" + p.getUniqueId() + ")"
                    + " failed: " + r.error() + ". Please give it to this player by hand.");
            lang.get().send(p, "money.refund-failed", "amount", shown);
        }
    }

    /** Vouchers for a player, from an admin. */
    public void give(Player p, int amount) {
        items.handOver(p.getUniqueId(), AmmoCatalog.VOUCHER, amount, null);
    }

    // ------------------------------------------------------------------ texts

    /** What a price takes from this player, for a text; without a player, the price for anybody. */
    public LocalText price(Player p, double amount) {
        return text(split(p, amount));
    }

    /** What the player has to pay with, for a text. */
    public LocalText owned(Player p) {
        double cash = cash() ? platform.wallet().balance(p) : 0;
        int carried = carried(p);
        return vouchers.enabled() && !cash() ? text(new Paid(true, carried, 0)) : text(new Paid(true, carried, cash));
    }

    public LocalText text(Paid paid) {
        if (paid.vouchers() == 0 && (paid.money() > 0 || !vouchers.enabled() || cash())) {
            return LocalText.of(net.kyori.adventure.text.Component.text(platform.wallet().format(paid.money())));
        }
        if (paid.money() <= 0) {
            return LocalText.key("money.vouchers", "vouchers", paid.vouchers());
        }
        return LocalText.key("money.vouchers-and-money", "vouchers", paid.vouchers(), "money", platform.wallet().format(paid.money()));
    }
}
