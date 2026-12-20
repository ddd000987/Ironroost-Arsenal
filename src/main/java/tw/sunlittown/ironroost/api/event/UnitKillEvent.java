package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.LivingEntity;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * A turret or drone killed a creature or player, decided once, at the hit that killed it.
 */
public final class UnitKillEvent extends IronroostEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UnitView unit;
    private final LivingEntity victim;

    public UnitKillEvent(UnitView unit, LivingEntity victim) {
        this.unit = unit;
        this.victim = victim;
    }

    public UnitView unit() {
        return unit;
    }

    public LivingEntity victim() {
        return victim;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
