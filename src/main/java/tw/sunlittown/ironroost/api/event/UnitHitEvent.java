package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.LivingEntity;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * Damage from a turret or drone really reached a target (after every plugin had its say).
 */
public final class UnitHitEvent extends IronroostEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UnitView unit;
    private final LivingEntity target;
    private final double damage;

    public UnitHitEvent(UnitView unit, LivingEntity target, double damage) {
        this.unit = unit;
        this.target = target;
        this.damage = damage;
    }

    public UnitView unit() {
        return unit;
    }

    public LivingEntity target() {
        return target;
    }

    public double damage() {
        return damage;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
