package tw.sunlittown.turrets.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import tw.sunlittown.ironroost.combat.DamageWatch;

/**
 * Reads, at the very end, whether a unit's damage event was cancelled and how much it finally dealt (plan 5.3). Only
 * reads; never changes the event. Every other plugin has had its say by then.
 */
public final class DamageMonitor implements Listener {

    private final DamageWatch watch;

    public DamageMonitor(DamageWatch watch) {
        this.watch = watch;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageEvent e) {
        if (watch.watching()) {
            watch.observe(e.getEntity().getUniqueId(), e.isCancelled(), e.isCancelled() ? 0 : e.getFinalDamage());
        }
    }
}
