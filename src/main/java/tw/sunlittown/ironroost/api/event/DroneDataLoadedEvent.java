package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

import java.util.List;

/**
 * A player's drone data is loaded on this server (after joining, or after moving from another server in a shared database): their drones can be summoned from now on.
 */
public final class DroneDataLoadedEvent extends IronroostEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final List<UnitView> drones;

    public DroneDataLoadedEvent(Player player, List<UnitView> drones) {
        this.player = player;
        this.drones = drones;
    }

    public Player player() {
        return player;
    }

    public List<UnitView> drones() {
        return List.copyOf(drones);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
