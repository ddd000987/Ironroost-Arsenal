package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.GunView;

/**
 * A player is about to fire a gun (API 1.1): it has a round (or the grenade to throw) and may fire. Cancel it and
 * nothing is fired or used up (no round, no wear, no grenade). An automatic gun calls it for every shot and stops
 * firing at the first cancelled one, until the key is pressed again.
 */
public final class GunShootEvent extends IronroostEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player shooter;
    private final GunView gun;
    private boolean cancelled;

    public GunShootEvent(Player shooter, GunView gun) {
        this.shooter = shooter;
        this.gun = gun;
    }

    public Player shooter() {
        return shooter;
    }

    /** The gun as it is before this shot. */
    public GunView gun() {
        return gun;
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
