package tw.sunlittown.ironroost.gun.reload;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoItem;

/**
 * Where a reload takes its ammo from: the player's inventory (the same items turrets and drones take, recognised by
 * the shared rule of {@code AmmoMatcher}) and their money. {@link PlatformAmmoPouch} is the real one.
 */
public interface AmmoPouch {

    /** How many items of this kind the player carries (main inventory and off hand, ammo bags included). */
    long count(Player p, AmmoItem kind);

    /** True if the player carries an infinite ammo box: their guns reload without taking ammo items. */
    default boolean infiniteBox(Player p) {
        return false;
    }

    /** Takes up to {@code max} items of this kind; returns how many were taken. */
    long take(Player p, AmmoItem kind, long max);

    /** Gives items of this kind back; what doesn't fit is dropped at the player's feet. */
    void give(Player p, AmmoItem kind, long items);

    /** True if money can be paid ({@code money.enabled} and an economy plugin that answers). */
    boolean economy();

    /** The player's money (0 without an economy). */
    double balance(Player p);

    /** Takes money; returns how much was really taken, or -1 if nothing was. */
    double takeMoney(Player p, double amount);

    /** Gives money back (a refund). */
    void giveMoney(Player p, double amount);

    /** The amount written the economy plugin's way. */
    String format(double amount);

    /** The amount really asked for a price ({@code money.whole-amounts} rounds it up, as for every other price). */
    default double price(double amount) {
        return amount;
    }

    /** Money a finished load step kept: it goes into {@code money.income-account}, as every other payment does. */
    default void collected(double amount) {
    }
}
