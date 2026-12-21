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

    BulletWorld EMPTY = (w, f, d, dist, s, i) -> null;
}
