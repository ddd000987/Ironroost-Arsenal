package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/**
 * A player is about to repair a turret, a drone (hurt or broken) or a gun. Cancel it and nothing is paid or repaired.
 *
 * @since API 1.2
 */
public final class RepairEvent extends IronroostEvent implements Cancellable {

    public enum Kind { TURRET, DRONE, GUN }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Kind kind;
    private final String type;
    private final double price;
    private boolean cancelled;

    public RepairEvent(Player player, Kind kind, String type, double price) {
        this.player = player;
        this.kind = kind;
        this.type = type;
        this.price = price;
    }

    public Player player() {
        return player;
    }

    public Kind kind() {
        return kind;
    }

    /** The turret, drone or gun type id. */
    public String type() {
        return type;
    }

    /** The money the repair costs this player (0 if it is free). */
    public double price() {
        return price;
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
