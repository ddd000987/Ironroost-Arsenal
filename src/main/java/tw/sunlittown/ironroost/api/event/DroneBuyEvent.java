package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/**
 * A player is about to buy (unlock) a drone type. Cancel it and nothing is paid or unlocked.
 */
public final class DroneBuyEvent extends IronroostEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String type;
    private boolean cancelled;

    public DroneBuyEvent(Player player, String type) {
        this.player = player;
        this.type = type;
    }

    public Player player() {
        return player;
    }

    public String type() {
        return type;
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
