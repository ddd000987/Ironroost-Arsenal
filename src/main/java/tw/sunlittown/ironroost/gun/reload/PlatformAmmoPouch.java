package tw.sunlittown.ironroost.gun.reload;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.platform.Wallet;

/**
 * The ammo pouch on a real (or fake) server: items through the platform's inventories, exactly as turrets and drones
 * take them ({@link PlayerItems.ItemMatch}, so only real ammo items count, never a renamed item or another plugin's),
 * items given back through the shared {@link AmmoService#handOver}, money through Vault ({@link Wallet}).
 */
public final class PlatformAmmoPouch implements AmmoPouch {

    private final Platform platform;
    private final AmmoService ammo;
    private final java.util.function.Supplier<tw.sunlittown.turrets.money.MoneyConfig> money;

    public PlatformAmmoPouch(Platform platform, AmmoService ammo) {
        this(platform, ammo, () -> null);
    }

    /** {@code money}: config.yml's {@code money} section now (switch, whole amounts, income account; R3). */
    public PlatformAmmoPouch(Platform platform, AmmoService ammo,
                             java.util.function.Supplier<tw.sunlittown.turrets.money.MoneyConfig> money) {
        this.platform = platform;
        this.ammo = ammo;
        this.money = money == null ? () -> null : money;
    }

    public long count(Player p, AmmoItem kind) {
        return platform.inventories().count(p, PlayerItems.ItemMatch.of(kind)) + ammo.bags().count(p, kind.id());
    }

    @Override
    public boolean infiniteBox(Player p) {
        return ammo.carriesBox(p);
    }

    /** Loose ammo first, then what the player's ammo bags hold. */
    public long take(Player p, AmmoItem kind, long max) {
        if (max <= 0) {
            return 0;
        }
        long loose = platform.inventories().take(p, PlayerItems.ItemMatch.of(kind), (int) Math.min(max, Integer.MAX_VALUE));
        return loose + ammo.bags().take(p, kind.id(), max - loose);
    }

    public void give(Player p, AmmoItem kind, long items) {
        if (items > 0) {
            ammo.handOver(p.getUniqueId(), kind, items, null);
        }
    }

    public boolean economy() {
        var m = money.get();
        if (m != null && !m.enabled()) {
            return false; // money.enabled: false turns off every money price, a reload's too
        }
        try {
            return platform.wallet().active();
        } catch (RuntimeException e) {
            return false;
        }
    }

    public double balance(Player p) {
        return economy() ? platform.wallet().balance(p) : 0;
    }

    public double takeMoney(Player p, double amount) {
        if (!economy()) {
            return -1;
        }
        Wallet.Result r = platform.wallet().take(p, amount);
        return r.ok() ? r.amount() : -1;
    }

    public void giveMoney(Player p, double amount) {
        if (amount > 0 && economy()) {
            platform.wallet().give(p, amount);
        }
    }

    @Override
    public double price(double amount) {
        var m = money.get();
        return m == null ? amount : m.round(amount);
    }

    @Override
    public void collected(double amount) {
        tw.sunlittown.turrets.upgrade.MoneyCost.collect(platform, money.get(), amount);
    }

    public String format(double amount) {
        return platform.wallet().format(amount);
    }
}
