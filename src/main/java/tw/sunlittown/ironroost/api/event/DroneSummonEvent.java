package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * A drone is about to come out (API 1.2). Cancel it and nothing changes: no cooldown starts, and a drone already out
 * stays out. The player is told only when they asked for it.
 */
public final class DroneSummonEvent extends IronroostEvent implements Cancellable {

    /** Why the drone comes out. */
    public enum Reason {
        /** The player asked: menu, command or hotkey. */
        ASKED,
        /** It comes back by itself to a player who arrives and left with it out. */
        RETURNED
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final UnitView drone;
    private final Reason reason;
    private boolean cancelled;

    public DroneSummonEvent(Player player, UnitView drone, Reason reason) {
        this.player = player;
        this.drone = drone;
        this.reason = reason;
    }

    public Player player() {
        return player;
    }

    public UnitView drone() {
        return drone;
    }

    public Reason reason() {
        return reason;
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
