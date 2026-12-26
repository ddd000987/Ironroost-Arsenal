package tw.sunlittown.ironroost.gun.projectile;

import org.bukkit.World;
import org.bukkit.util.Vector;

import java.util.UUID;

/** Traces a bullet's path through a world (blocks and living entities). The server's is in {@code BukkitGunPort}. */
@FunctionalInterface
public interface BulletWorld {

    /**
     * The first thing on the straight segment from {@code from} along {@code direction} (a unit vector) for
     * {@code distance} blocks, for a bullet {@code size} blocks wide; {@code ignore} (the shooter) is never hit; null
     * when the path is clear. Passable blocks (grass, open doors) and fluids don't stop it.
     */
    BulletHit trace(World world, Vector from, Vector direction, double distance, double size, UUID ignore);

    /**
     * As {@link #trace(World, Vector, Vector, double, double, UUID)}, also passing through the entities in
     * {@code passed} (the ones a piercing bullet already went through). The plain trace is used when it is empty;
     * a world that can't skip entities stops at them again.
     */
    default BulletHit trace(World world, Vector from, Vector direction, double distance, double size, UUID ignore,
                            java.util.Set<UUID> passed) {
        return trace(world, from, direction, distance, size, ignore);
    }

    /**
     * The first block on the segment, ignoring entities (thrown grenades fly through them), with the face that was hit
     * ({@link BulletHit#face}); null when no block is on it.
     */
    default BulletHit traceBlocks(World world, Vector from, Vector direction, double distance) {
        return null;
    }

    /**
     * How far the segment goes before it comes to a chunk that isn't loaded ({@code distance} if it doesn't). Nothing
     * beyond is hit, and whatever flies is gone there: the server would take the hills in such a chunk for air.
     */
    default double reach(World world, Vector from, Vector direction, double distance) {
        return distance;
    }

    BulletWorld EMPTY = (w, f, d, dist, s, i) -> null;
}
