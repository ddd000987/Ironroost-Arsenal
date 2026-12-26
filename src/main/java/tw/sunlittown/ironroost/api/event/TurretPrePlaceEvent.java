package tw.sunlittown.ironroost.api.event;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/**
 * A player is about to place a turret, after every rule of Ironroost-Arsenal allowed it (API 1.2). Cancel it and the
 * block isn't placed and the item is kept.
 */
public final class TurretPrePlaceEvent extends IronroostEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String type;
    private final int level;
    private final Location location;
    private boolean cancelled;

    public TurretPrePlaceEvent(Player player, String type, int level, Location location) {
        this.player = player;
        this.type = type;
        this.level = level;
        this.location = location;
    }

    public Player player() {
        return player;
    }

    /** The turret type's id. */
    public String type() {
        return type;
    }

    /** The level it will have. */
    public int level() {
        return level;
    }

    /** Where its block goes (a copy). */
    public Location location() {
        return location.clone();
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
