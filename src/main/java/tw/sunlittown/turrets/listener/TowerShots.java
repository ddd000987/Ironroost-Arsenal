package tw.sunlittown.turrets.listener;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.util.Vector;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.health.Towers;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Lets the game's own projectiles (arrows, fireballs, potions…) hit the upper halves of turrets: the game lets them fly
 * through the entity that stands for one. Each is looked at once a tick, with the way it is about to go.
 */
public final class TowerShots implements Listener {

    private final TurretsCore core;
    /** The projectiles in the air and where each was last looked at. */
    private final Map<Projectile, Location> flying = new HashMap<>();

    public TowerShots(TurretsCore core) {
        this.core = core;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (e.getEntity() instanceof Projectile p && !(p instanceof FishHook)) {
            flying.put(p, p.getLocation());
        }
    }

    /** Every tick, before the projectiles move. */
    public void tick() {
        for (Iterator<Map.Entry<Projectile, Location>> i = flying.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Projectile, Location> e = i.next();
            Projectile p = e.getKey();
            if (!p.isValid() || p.isOnGround()) {
                i.remove();
                continue;
            }
            Location now = p.getLocation();
            Location from = e.getValue().getWorld() == now.getWorld() ? e.getValue() : now;
            if (strike(p, from, now.toVector().add(p.getVelocity()))) {
                i.remove();
            } else {
                e.setValue(now);
            }
        }
    }

    private boolean strike(Projectile p, Location from, Vector to) {
        Vector way = to.subtract(from.toVector());
        double length = way.length();
        if (length < 1e-6) {
            return false;
        }
        way.multiply(1 / length);
        Towers.Hit hit = core.towers().hit(from.getWorld().getName(), from.toVector(), way, length);
        Entity tower = hit == null ? null : core.platform().visuals().upperHalf(hit.turret().id());
        if (tower == null || hit.along() > 1e-6 && from.getWorld().rayTraceBlocks(from, way, hit.along(),
                FluidCollisionMode.NEVER, true) != null) {
            return false;
        }
        p.hitEntity(tower, hit.point());
        return true;
    }
}
