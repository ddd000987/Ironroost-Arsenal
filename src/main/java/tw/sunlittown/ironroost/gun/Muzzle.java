package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;

import java.util.List;

/**
 * Where a gun's muzzle is seen. Bullets are traced from the shooter's eyes, but their flash, tracer and rocket are shown
 * to start at the muzzle, which is one place on the shooter's own screen (the gun in the first person view) and another
 * for everyone else (the gun in the player model's raised hand), so each group gets its own {@link View}.
 *
 * <p>The numbers were measured on the bundled models of both pack styles; a gun only sets how far its muzzle is from
 * the shooter ({@code effects.shoot.muzzle}; the others see it a little nearer). All of this is looks: nothing here changes a hit.
 */
final class Muzzle {

    /** {@code reach} of a gun whose file doesn't say. */
    static final double DEFAULT_REACH = 1.1;

    /** First person: right of and below the eyes; the model is drawn this much longer than the others see it. */
    private static final double OWN_RIGHT = 0.5;
    private static final double OWN_UP = -0.33;
    private static final double OWN_LONGER = 1.31;
    /** First person with the sights before the eyes ({@code aim} state models). */
    private static final double SIGHTS_UP = -0.12;

    /** Third person: the shoulder the arm turns about, and the muzzle over it with the arm as a spear or aimed holds it. */
    private static final double SHOULDER_UP = -0.33;
    private static final double HIP_RIGHT = 0.32;
    private static final double HIP_UP = -0.20;
    private static final double HIP_NEARER = 0.13;
    private static final double RAISED_RIGHT = 0.04;
    private static final double RAISED_UP = 0.17;
    private static final double RAISED_NEARER = 0.06;

    /** From a muzzle that is behind something the line starts just below the eyes. */
    private static final double BLOCKED_UP = -0.15;
    /** Blocks ahead of the muzzle that must be free. */
    private static final double CLEAR = 5;
    private static final double MARGIN = 0.3;

    /** The players who see a shot start at {@code start}, and where its empty case leaves the gun. */
    record View(List<Player> viewers, Vector start, Vector breech) {
        View from(Vector other) {
            return new View(viewers, other, breech);
        }
    }

    /**
     * How the gun is held.
     *
     * @param side   1 in the right hand, -1 in the left
     * @param zoom   how much the shooter's view is magnified (1 = not): the gun on the screen isn't
     * @param sights the shooter sees the gun before their eyes
     * @param raised the others see both arms raised ({@link AimPose})
     */
    record Hold(int side, double zoom, boolean sights, boolean raised) {
    }

    private Muzzle() {
    }

    /** The shooter's view, then the others' if there are any. */
    static List<View> views(Location eye, double reach, Hold hold, Player shooter, List<Player> others, BulletWorld world) {
        double ahead = CLEAR;
        BulletHit wall = world.traceBlocks(eye.getWorld(), eye.toVector(), eye.getDirection(), CLEAR);
        if (wall != null) {
            ahead = wall.along();
        }
        Vector clearTo = at(eye, 0, 0, Math.max(0, ahead - MARGIN));
        View own = new View(List.of(shooter), clear(eye, own(eye, reach, hold), clearTo, world),
                at(eye, 0.34 * hold.side() / hold.zoom(), -0.10 / hold.zoom(), 0.42));
        if (others.isEmpty()) {
            return List.of(own);
        }
        return List.of(own, new View(others, clear(eye, others(eye, reach, hold), clearTo, world),
                others(eye, reach * 0.45, hold)));
    }

    /** Where the shooter sees the muzzle in the first person view (at the game's default field of view). */
    static Vector own(Location eye, double reach, Hold hold) {
        double far = reach * OWN_LONGER;
        return hold.sights() ? at(eye, 0, SIGHTS_UP / hold.zoom(), far)
                : at(eye, OWN_RIGHT * hold.side() / hold.zoom(), OWN_UP / hold.zoom(), far);
    }

    /** Where the others see the muzzle of the gun in the player's hand: the arm turns up and down with the head. */
    static Vector others(Location eye, double reach, Hold hold) {
        Vector v = hold.raised() ? at(eye, RAISED_RIGHT * hold.side(), RAISED_UP, reach - RAISED_NEARER)
                : at(eye, HIP_RIGHT * hold.side(), HIP_UP, reach - HIP_NEARER);
        return v.setY(v.getY() + SHOULDER_UP);
    }

    /** {@code muzzle}, or a place below the eyes when a block is between the eyes, the muzzle and where it points. */
    private static Vector clear(Location eye, Vector muzzle, Vector clearTo, BulletWorld world) {
        return free(eye, eye.toVector(), muzzle, world) && free(eye, muzzle, clearTo, world) ? muzzle
                : at(eye, 0, BLOCKED_UP, 0);
    }

    private static boolean free(Location eye, Vector from, Vector to, BulletWorld world) {
        Vector way = to.clone().subtract(from);
        double length = way.length();
        return length < 1e-6 || world.traceBlocks(eye.getWorld(), from, way.multiply(1 / length), length) == null;
    }

    /** A point right of, above and ahead of the eyes, turned as they look. */
    private static Vector at(Location eye, double right, double up, double ahead) {
        double yaw = Math.toRadians(eye.getYaw());
        Vector forward = eye.getDirection();
        Vector side = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vector over = side.clone().crossProduct(forward);
        return eye.toVector().add(side.multiply(right)).add(over.multiply(up)).add(forward.multiply(ahead));
    }
}
