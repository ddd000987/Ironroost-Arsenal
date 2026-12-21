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
     * The first block on the segment, ignoring entities (thrown grenades fly through them), with the face that was hit
     * ({@link BulletHit#face}); null when no block is on it.
     */
    default BulletHit traceBlocks(World world, Vector from, Vector direction, double distance) {
        return null;
    }

    BulletWorld EMPTY = (w, f, d, dist, s, i) -> null;
}
