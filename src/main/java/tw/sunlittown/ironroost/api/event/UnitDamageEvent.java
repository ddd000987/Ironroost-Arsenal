package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.LivingEntity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * A turret or drone is about to hurt a target (API 1.2), after Ironroost-Arsenal's own scaling and before armour and the
 * server's damage event. Cancel it, or set the damage to 0, and the hit does nothing: no damage, no hit effects, no kill
 * credit (its ammo stays paid). Healing isn't damage.
 */
public final class UnitDamageEvent extends IronroostEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UnitView unit;
    private final LivingEntity target;
    private double damage;
    private boolean cancelled;

    public UnitDamageEvent(UnitView unit, LivingEntity target, double damage) {
        this.unit = unit;
        this.target = target;
        this.damage = damage;
    }

    /** The turret or drone that hits. */
    public UnitView unit() {
        return unit;
    }

    /** Who is hit (for somebody's drone, its armour stand). */
    public LivingEntity target() {
        return target;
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
