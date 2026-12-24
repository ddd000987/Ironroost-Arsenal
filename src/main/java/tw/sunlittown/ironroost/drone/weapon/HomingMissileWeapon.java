package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.drone.Worlds;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.turrets.platform.ProjectileLook;

/** The missile drone ({@code homing_missile}): a missile that follows its target, and never anybody else, and explodes. */
public final class HomingMissileWeapon implements DroneWeapon {

    public static final String ID = "homing_missile";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int fire(DroneShot shot) {
        int launched = 0;
        for (LivingEntity target : shot.targets()) {
            if (!shot.launch(new Missile(shot, target))) {
                break; // too many in the air
            }
            shot.fired();
            launched++;
        }
        if (launched > 0) {
            shot.shootEffect();
        }
        return launched;
    }

    /**
     * A missile that flies at one {@code speed} and turns towards its target by at most {@code turn-degrees} a tick.
     * A target near enough to be inside its turning circle is turned to at once, so it doesn't circle one it can't reach.
     */
    private static final class Missile extends BlastProjectile {

        /** However slowly it turns, it doesn't turn at once towards a target further away than this (blocks). */
        private static final double MOST_CLOSE_IN = 4;

        private final double speed;
        private final double turn;
        /** Nearer than this the target may be inside its turning circle. */
        private final double closeIn;
        private final boolean explodesWhenTargetDies;
        /** Its direction, one block long; null until its first tick. */
        private Vector heading;

        Missile(DroneShot shot, LivingEntity target) {
            super(shot, ID, target, shot.section(ID).getBoolean("blast-hurts", true), ProjectileLook.MISSILE, 0.6);
            speed = setting(shot, ID, "speed", 0.8, 0.05, 4);
            turn = Math.toRadians(setting(shot, ID, "turn-degrees", 25, 5, 180));
            closeIn = Math.min(MOST_CLOSE_IN, 2 * speed / turn);
            explodesWhenTargetDies = !"FADE".equalsIgnoreCase(shot.section(ID).getString("when-target-dies", "EXPLODE").trim());
        }

        @Override
        public boolean step() {
            // the server also calls an entity dead that only left (a player who quit); that one still has health
            if (target.isDead() && target.getHealth() <= 0) {
                return !explodesWhenTargetDies || explode(at);
            }
            if (target.isDead() || !target.isValid() || !Worlds.same(at, target.getLocation())
                    || !shot.stillTarget(target, target.getLocation())) {
                return true; // it falls away
            }
            Vector way = Aim.point(target).toVector().subtract(at.toVector());
            double left = way.length();
            if (left < 1e-6) {
                return explode(at);
            }
            way.multiply(1 / left);
            heading = heading == null || left < closeIn ? way : turned(heading, way, turn);
            return fly(at.clone().add(heading.clone().multiply(Math.min(speed, left))), false);
        }

        /** {@code from} turned towards {@code to} by at most {@code most} radians (all of them one block long). */
        private static Vector turned(Vector from, Vector to, double most) {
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
}
