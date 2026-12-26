package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Particles that are also seen from far away. The server sends a particle only to players within {@link #NEAR} blocks;
 * those farther off get it one by one, marked so that their game doesn't leave it out. Only for what matters at a
 * distance (missiles, blasts, where a bullet hits), as each of those players is sent a packet of their own.
 */
public final class FarParticles {

    /** Blocks within which the server itself shows a particle, measured from the middle of the block a player stands in. */
    static final double NEAR = 32;
    /** Blocks from which nothing is sent any more: farther than most players see at all. */
    public static final double FAR = 256;

    private FarParticles() {
    }

    /** Shows a particle to everyone within {@code reach} blocks. {@code data} is null for a particle that needs none. */
    public static <T> void show(World world, Particle particle, Location at, int count, double x, double y, double z,
                                double speed, T data, double reach) {
        if (data == null) {
            world.spawnParticle(particle, at, count, x, y, z, speed);
        } else {
            world.spawnParticle(particle, at, count, x, y, z, speed, data);
        }
        for (Player p : world.getPlayers()) {
            double far = distanceSquared(p.getLocation(), at);
            if (far >= NEAR * NEAR && far <= reach * reach) {
                p.spawnParticle(particle, at, count, x, y, z, speed, data, true);
            }
        }
    }

    /** As the server measures it, so that nobody gets a particle twice or not at all. */
    private static double distanceSquared(Location player, Location at) {
        double x = player.getBlockX() + 0.5 - at.getX(), y = player.getBlockY() + 0.5 - at.getY(),
                z = player.getBlockZ() + 0.5 - at.getZ();
        return x * x + y * y + z * z;
    }
}
