package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.LivingEntity;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

import java.util.List;

/**
 * A turret or drone fired (its rounds are paid for). Not cancellable: it tells what happened.
 */
public final class UnitFireEvent extends IronroostEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UnitView unit;
    private final List<LivingEntity> targets;

    public UnitFireEvent(UnitView unit, List<LivingEntity> targets) {
        this.unit = unit;
        this.targets = targets;
    }

    public UnitView unit() {
        return unit;
    }

    /**
     * Whom it shot at; empty when somebody who flies a drone by hand fired at nobody in particular, or when an anti-air
     * turret fired at a missile, a shell or a drone.
     */
    public List<LivingEntity> targets() {
        return List.copyOf(targets);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
