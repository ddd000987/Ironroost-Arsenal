package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.platform.ProjectileLook;

/**
 * The mortar drone ({@code mortar}): lobbed shells that explode where they come down, which is where the target stood
 * when they were fired.
 */
public final class MortarWeapon implements DroneWeapon {

    public static final String ID = "mortar";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int fire(DroneShot shot) {
        int launched = 0;
        for (LivingEntity target : shot.targets()) {
            if (!shot.launch(new Shell(shot, target))) {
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
     * A shell thrown so that the top of its arc is {@code arc-height} (and {@code arc-per-block} for each block of
     * distance) above the higher of its two ends. {@code gravity} then gives how long it rises and falls; over the
     * ground it goes at one speed.
     */
    private static final class Shell extends BlastProjectile {

        /** It comes down a little above the target's feet, so that the floor isn't taken for a wall. */
        private static final double ABOVE_FLOOR = 0.25;

        private final Location from;
        private final Location to;
        private final double top;
        private final double gravity;
        private final double rising;
        private final double ticks;
        private int tick;

        Shell(DroneShot shot, LivingEntity target) {
            super(shot, ID, target, true, ProjectileLook.MORTAR, 0.4);
            from = shot.muzzle();
            to = target.getLocation().add(0, ABOVE_FLOOR, 0);
            double distance = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
            gravity = setting(shot, ID, "gravity", 0.05, 0.005, 1);
            top = Math.max(from.getY(), to.getY()) + setting(shot, ID, "arc-height", 4, 0.5, 64)
                    + distance * setting(shot, ID, "arc-per-block", 0.25, 0, 4);
            rising = Math.sqrt(2 * (top - from.getY()) / gravity);
            ticks = rising + Math.sqrt(2 * (top - to.getY()) / gravity);
        }

        @Override
        public Location goal() {
            return to.clone();
        }

        @Override
        public boolean step() {
            tick++;
            if (tick >= ticks) {
                return fly(to, true);
            }
            double share = tick / ticks;
            double fromTop = tick - rising;
            return fly(new Location(from.getWorld(), from.getX() + (to.getX() - from.getX()) * share,
                    top - gravity / 2 * fromTop * fromTop, from.getZ() + (to.getZ() - from.getZ()) * share), false);
        }
    }
}
