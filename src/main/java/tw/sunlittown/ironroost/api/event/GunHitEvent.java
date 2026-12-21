package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/**
 * A gun's bullet or explosion is about to hurt a creature or player (API 1.1), after the protection rules let it (no-PvP
 * areas, friendly fire and claims never get this far). The damage can still be changed or the hit cancelled here; the
 * server's own damage event comes after it, where armour and other plugins have their say.
 */
public final class GunHitEvent extends IronroostEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player shooter;
    private final String gunType;
    private final LivingEntity target;
    private final String zone;
    private final boolean explosion;
    private double damage;
    private boolean cancelled;

    public GunHitEvent(Player shooter, String gunType, LivingEntity target, double damage, String zone, boolean explosion) {
        this.shooter = shooter;
        this.gunType = gunType;
        this.target = target;
        this.damage = damage;
        this.zone = zone;
        this.explosion = explosion;
    }

    public Player shooter() {
        return shooter;
    }

    /** The type of the gun that fired (the player may hold another one by now). */
    public String gunType() {
        return gunType;
    }

    public LivingEntity target() {
        return target;
    }

    /**
     * Where a bullet hit: {@code head}, {@code body}, {@code arms}, {@code legs} or {@code feet}; {@code explosion} for
     * an explosion's damage.
     */
    public String zone() {
        return zone;
    }

    /** True for an explosion's damage (a grenade, a rocket), false for a bullet. */
    public boolean explosion() {
        return explosion;
    }

    /** The damage the hit will deal, before armour. */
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
