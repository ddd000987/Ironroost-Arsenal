package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

/** Where units aim at an entity. */
public final class Aim {

    private Aim() {
    }

    /** The middle of the entity's body. */
    public static Location point(LivingEntity e) {
        return e.getLocation().clone().add(0, e.getHeight() * 0.5, 0);
    }

    /** {@code from} turned towards {@code to} by at most {@code most} radians (all of them one block long). */
    public static Vector turned(Vector from, Vector to, double most) {
        double cos = Math.max(-1, Math.min(1, from.dot(to)));
        if (Math.acos(cos) <= most) {
            return to;
        }
        Vector side = to.clone().subtract(from.clone().multiply(cos));
        if (side.lengthSquared() < 1e-9) { // straight back: any side will do
            side = Math.abs(from.getY()) < 0.9 ? new Vector(-from.getZ(), 0, from.getX()) : new Vector(1, 0, 0);
        }
        return from.clone().multiply(Math.cos(most)).add(side.normalize().multiply(Math.sin(most))).normalize();
    }
}
