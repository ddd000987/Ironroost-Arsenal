package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * A turret was removed (picked up, broken, destroyed or removed by an admin); {@code player} is null when nobody did it.
 */
public final class TurretRemoveEvent extends IronroostEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final UnitView turret;

    public TurretRemoveEvent(Player player, UnitView turret) {
        this.player = player;
        this.turret = turret;
    }

    public Player player() {
        return player;
    }

    public UnitView turret() {
        return turret;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
