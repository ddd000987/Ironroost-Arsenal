package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/**
 * A player is about to buy something in the shop. Cancel it and nothing is paid or given. A drone purchase calls
 * {@link DroneBuyEvent} first.
 *
 * @since API 1.2
 */
public final class ShopPurchaseEvent extends IronroostEvent implements Cancellable {

    /** What is bought; {@code AMMO} includes ammo bags and the infinite ammo box. */
    public enum Kind { GUN, TURRET, DRONE, CONTROLLER, AMMO }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Kind kind;
    private final String item;
    private final int amount;
    private final double price;
    private final String store;
    private boolean cancelled;

    public ShopPurchaseEvent(Player player, Kind kind, String item, int amount, double price, String store) {
        this.player = player;
        this.kind = kind;
        this.item = item;
        this.amount = amount;
        this.price = price;
        this.store = store;
    }

    public Player player() {
        return player;
    }

    public Kind kind() {
        return kind;
    }

    /** The type id of the gun, turret, drone or ammo; {@code controller} for a drone controller. */
    public String item() {
        return item;
    }

    /** How many items the player gets. */
    public int amount() {
        return amount;
    }

    /** The money part of the price after the player's discount (0 if it asks for none). Item parts aren't in it. */
    public double price() {
        return price;
    }

    /** The id of the store it is bought in, or null outside a store. */
    public String store() {
        return store;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
