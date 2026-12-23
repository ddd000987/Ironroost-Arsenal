package tw.sunlittown.turrets.listener;

import io.papermc.paper.event.entity.EntityKnockbackEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.UUID;
import java.util.function.Predicate;

/** Keeps the many small hits of fast weapons ({@code ignore-hurt-cooldown}) from pushing their target away. */
public final class SteadyHitListener implements Listener {

    private final Predicate<UUID> steady;

    public SteadyHitListener(Predicate<UUID> steady) {
        this.steady = steady;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onKnockback(EntityKnockbackEvent e) {
        if (steady.test(e.getEntity().getUniqueId())) {
            e.setCancelled(true);
        }
    }
}
