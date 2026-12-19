package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

import java.util.Collection;

/** The little world access target finding needs; the server gives the real one, tests a stand-in. Main thread only. */
public interface WorldView {

    /** Living entities within {@code radius} of the point (a rough box search; exact distance is checked later). */
    Collection<LivingEntity> nearby(Location centre, double radius);

    /** True if no solid block stands between the point and the entity. */
    boolean clearLine(Location from, LivingEntity target);
}
