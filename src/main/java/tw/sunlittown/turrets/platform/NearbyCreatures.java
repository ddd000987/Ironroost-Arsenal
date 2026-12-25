package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The living entities around a place. The server looks at every entity in the area for each question, the displays that
 * turrets are made of included, so turrets standing together would each pay for all the others. Here units near one
 * another share one look for a few ticks: less than turrets wait between two searches. Who is in reach is always told by
 * where they are now; only one that has just come into the world may be seen those few ticks later. Main thread only.
 */
final class NearbyCreatures {

    /** Asks the server; {@code radius} blocks in every direction. */
    @FunctionalInterface
    interface Search {
        Collection<LivingEntity> in(World world, double x, double y, double z, double radius);
    }

    /** Smaller areas (blasts) are cheap, and are always asked for anew. */
    static final double LEAST = 12;
    /** How much wider a shared look is, and how near two units have to be for one. */
    static final double MARGIN = 16;
    /** Ticks a look is used for. */
    static final int TICKS = 4;

    private record Look(long tick, World world, double x, double y, double z, double radius, List<LivingEntity> found) {

        boolean covers(World w, double cx, double cy, double cz, double r) {
            return world.equals(w) && apart(cx, cy, cz) + r <= radius;
        }

        double apart(double cx, double cy, double cz) {
            return Math.max(Math.abs(cx - x), Math.max(Math.abs(cy - y), Math.abs(cz - z)));
        }
    }

    private final Search search;
    private final List<Look> looks = new ArrayList<>();

    NearbyCreatures(Search search) {
        this.search = search;
    }

    /** Living entities whose box touches the one of {@code radius} blocks in every direction around the place. */
    Collection<LivingEntity> around(Location centre, double radius, long tick) {
        World w = centre.getWorld();
        double x = centre.getX(), y = centre.getY(), z = centre.getZ();
        if (radius < LEAST) {
            return search.in(w, x, y, z, radius);
        }
        looks.removeIf(l -> tick - l.tick >= TICKS);
        boolean neighbour = false;
        for (Look l : looks) {
            if (l.covers(w, x, y, z, radius)) {
                return within(l, x, y, z, radius);
            }
            neighbour |= l.world.equals(w) && l.apart(x, y, z) <= MARGIN;
        }
        // a unit on its own looks no farther than it needs; the second one near it looks for all of them
        double reach = neighbour ? radius + MARGIN : radius;
        Look l = new Look(tick, w, x, y, z, reach, List.copyOf(search.in(w, x, y, z, reach)));
        looks.add(l);
        return neighbour ? within(l, x, y, z, radius) : l.found;
    }

    private static List<LivingEntity> within(Look l, double x, double y, double z, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : l.found) {
            double side = radius + e.getWidth() / 2, ey = e.getY();
            if (Math.abs(e.getX() - x) < side && Math.abs(e.getZ() - z) < side && ey < y + radius
                    && ey + e.getHeight() > y - radius && e.isValid() && e.getWorld().equals(l.world)) {
                out.add(e);
            }
        }
        return out;
    }

    /** Lets go of what was found, so that no world or entity is kept from being unloaded. */
    void clear() {
        looks.clear();
    }

    boolean isEmpty() {
        return looks.isEmpty();
    }
}
