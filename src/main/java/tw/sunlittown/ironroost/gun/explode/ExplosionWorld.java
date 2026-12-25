package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * What explosions read from the world (G05): blocks, living entities near a point, their boxes, and whether blocks stand
 * between two points. The server's is in {@code BukkitGunPort}; the tests use a stand-in. Main thread only.
 */
public interface ExplosionWorld {

    BlockInfo block(World world, int x, int y, int z);

    /**
     * True if a block with a collision shape is on the straight segment from {@code a} to {@code b}
     * (WeaponMechanics' {@code TraceCollision.BLOCK}): the explosion can't reach that point.
     */
    boolean blocked(World world, Vector a, Vector b);

    /** True if a block nobody can see through stands between two points (glass and bars don't hide what is behind them). */
    default boolean hidden(World world, Vector a, Vector b) {
        return blocked(world, a, b);
    }

    /** Living entities whose position is within a cube of half-size {@code reach} around {@code center}. */
    List<LivingEntity> nearby(World world, Vector center, double reach);

    /** The entity's hit box. */
    default BoundingBox box(LivingEntity e) {
        return e.getBoundingBox();
    }

    /** A world with nothing in it (a platform without guns). */
    ExplosionWorld EMPTY = new ExplosionWorld() {
        public BlockInfo block(World world, int x, int y, int z) { return BlockInfo.AIR; }
        public boolean blocked(World world, Vector a, Vector b) { return false; }
        public List<LivingEntity> nearby(World world, Vector center, double reach) { return List.of(); }
    };
}
