package tw.sunlittown.turrets.upgrade;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.Lang;

import java.util.List;

/**
 * One part of an upgrade's price (items, money). An upgrade with several parts first asks every
 * part {@link #canPay}, then takes them one by one; if one fails, the parts already taken are refunded.
 */
public interface Cost {

    boolean canPay(Player p);

    /** Takes the price. Returns false (having taken nothing) if the player can't pay. */
    boolean pay(Player p);

    /** Gives back what {@link #pay} took. */
    void refund(Player p);

    /** Called once every part has been paid and the upgrade went through (nothing will be refunded). */
    default void settled(Player p) {
    }

    /**
     * False if this part can't be paid by anyone right now (for example money with no economy plugin).
     * The menu then says the price can't be paid, instead of "not enough".
     */
    default boolean available() {
        return true;
    }

    /** Parts are paid from the lowest number up. Items are 0; money is 100, so it's taken last. */
    default int order() {
        return 0;
    }

    /** Menu lines describing this part, showing whether the player has enough. */
    List<Component> describe(Player p, Lang lang);
}
