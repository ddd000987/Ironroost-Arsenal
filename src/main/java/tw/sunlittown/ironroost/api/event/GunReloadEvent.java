package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.GunView;

/**
 * A player is about to start reloading a gun (API 1.1): the magazine has room and they have ammo (or money) for it.
 * Cancel it and the reload doesn't start: nothing is taken or loaded.
 */
public final class GunReloadEvent extends IronroostEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final GunView gun;
    private final String ammo;
    private boolean cancelled;

    public GunReloadEvent(Player player, GunView gun, String ammo) {
        this.player = player;
        this.gun = gun;
        this.ammo = ammo;
    }

    public Player player() {
        return player;
    }

    /** The gun as it is before the reload. */
    public GunView gun() {
        return gun;
    }

    /** The ammo kind the reload loads (a code from ammo.yml), "" for a gun that loads with money or needs none. */
    public String ammo() {
        return ammo;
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
