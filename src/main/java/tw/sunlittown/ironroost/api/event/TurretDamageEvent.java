package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * A turret with health is about to be hurt (API 1.3), after the settings said whose hits count and scaled them. Cancel it,
 * or set the damage to 0, and the hit does nothing: no health is lost, there is no hit sound and the owner isn't told. The
 * turrets still remember the player as an attacker. Changing a turret's health by command calls no event.
 */
public final class TurretDamageEvent extends IronroostEvent implements Cancellable {

    public enum Cause {
        /** A player hit it with a hand, a weapon or a knife. */
        MELEE,
        /** An arrow or another projectile, or a bullet of a gun or of a drone flown by hand. */
        PROJECTILE,
        /** An explosion on it or near it, of anything. */
        EXPLOSION,
        /** Anything else. */
        OTHER
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final UnitView turret;
    private final Player damager;
    private final Cause cause;
    private double damage;
    private boolean cancelled;

    public TurretDamageEvent(UnitView turret, Player damager, Cause cause, double damage) {
        this.turret = turret;
        this.damager = damager;
        this.cause = cause;
        this.damage = damage;
    }

    /** The turret, as it is before the hit. */
    public UnitView turret() {
        return turret;
    }

    /** The player who hurts it, or null when no player is known to (a mob, a dispenser, a creeper). */
    public Player damager() {
        return damager;
    }

    public Cause cause() {
        return cause;
    }

    /** The health it will lose; it can be more than it has left. */
    public double damage() {
        return damage;
    }

    /** Changes the damage (0 or more; a number that isn't one is ignored). */
    public void setDamage(double damage) {
        if (Double.isFinite(damage) && damage >= 0) {
            this.damage = damage;
        }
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
