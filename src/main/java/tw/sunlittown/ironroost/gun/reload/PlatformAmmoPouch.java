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

    public PlatformAmmoPouch(Platform platform, AmmoService ammo) {
        this.platform = platform;
        this.ammo = ammo;
    }

    public long count(Player p, AmmoItem kind) {
        return platform.inventories().count(p, PlayerItems.ItemMatch.of(kind));
    }

    public long take(Player p, AmmoItem kind, long max) {
        if (max <= 0) {
            return 0;
        }
        return platform.inventories().take(p, PlayerItems.ItemMatch.of(kind), (int) Math.min(max, Integer.MAX_VALUE));
    }

    public void give(Player p, AmmoItem kind, long items) {
        if (items > 0) {
            ammo.handOver(p.getUniqueId(), kind, items, null);
        }
    }

    public boolean economy() {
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

    public String format(double amount) {
        return platform.wallet().format(amount);
    }
}
