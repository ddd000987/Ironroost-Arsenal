package tw.sunlittown.turrets.listener;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.function.Consumer;

/**
 * Passes on every entity that comes into the world (spawned, or back with its chunk), so a turret's display entity that
 * nobody holds any more can be removed.
 */
public final class TurretEntityListener implements Listener {

    private final Consumer<Entity> added;

    public TurretEntityListener(Consumer<Entity> added) {
        this.added = added;
    }

    @EventHandler
    public void onAdd(EntityAddToWorldEvent e) {
        added.accept(e.getEntity());
    }
}
