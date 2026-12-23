package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.combat.Impact;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.turrets.combat.SiegeAttack;

/**
 * The flamethrower drone ({@code flamethrower}): each action sends one jet of flame from the drone towards where its
 * target stood. The jet moves {@code step-distance} blocks every {@code step-ticks} ticks, for at most
 * {@code max-steps} steps, and stops at the first wall. When it reaches its target (within {@code hit-radius}) the
 * target is hit once, after the rules are checked again where the jet is, and a target really hit may be set alight
 * ({@code ignite-chance}, {@code burn-ticks}). A jet is paid for once when it starts, whatever it reaches; once the
 * drone is put away the jet is gone, with no damage left to come. A jet that missed (its target moved) goes out once
 * it is {@code max-distance} blocks from the drone (by default the drone's range plus {@code hit-radius}), and never
 * into an unloaded chunk.
 *
 * <p>Its behaviour is rewritten from the flamethrower drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class FlamethrowerWeapon implements DroneWeapon {

    public static final String ID = "flamethrower";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int fire(DroneShot shot) {
        int launched = 0;
        for (LivingEntity target : shot.targets()) {
            Jet jet = new Jet(shot, target);
            if (shot.launch(jet)) {
                shot.fired();
                launched++;
            }
        }
        if (launched > 0) {
            shot.shootEffect();
        }
        return launched;
    }

    private static final class Jet implements DroneShot.Projectile {
        private final DroneShot shot;
        private final LivingEntity target;
        private final Vector step;
        private final int every;
        private final int maxSteps;
        private final double radius;
        private final String particle;
        private final Location start;
        private final double maxDistanceSquared;
        private final Impact impact = new Impact(0);
        private Location at;
        private int ticks;
        private int steps;

        Jet(DroneShot shot, LivingEntity target) {
            this.shot = shot;
            this.target = target;
            this.at = shot.muzzle();
            this.every = Math.max(1, (int) shot.number(ID, "step-ticks", 2));
            this.maxSteps = Math.max(1, (int) shot.number(ID, "max-steps", 160));
            this.radius = Math.max(0.1, shot.number(ID, "hit-radius", 1.1));
            this.particle = shot.section(ID).getString("particle", "FLAME");
            this.start = at.clone();
            double far = Math.max(radius, shot.number(ID, "max-distance", shot.values().range() + radius));
            this.maxDistanceSquared = far * far;
            Vector d = Aim.point(target).toVector().subtract(at.toVector());
            double len = d.length();
            double space = Math.max(0.05, shot.number(ID, "step-distance", 0.9));
            this.step = len < 1e-6 ? new Vector() : d.multiply(space / len);
        }

        public Location location() {
            return at.clone();
        }

        public boolean step() {
            if (ticks++ % every != 0) {
                return false;
            }
            if (target.isDead() || !target.isValid()) {
                return true;
            }
            if (Hits.near(target, at, radius)) {
                if (impact.land() && shot.mayHit(target, at, SiegeAttack.Splash.TARGET_ONLY, target)) {
                    DamageResult r = shot.strike(target, shot.values().rollDamage(shot.random()), at);
                    Hits.ignite(shot, ID, target, r);
                }
                return true;
            }
            if (steps++ >= maxSteps || step.lengthSquared() == 0) {
                return true;
            }
            Location next = at.clone().add(step);
            if (next.distanceSquared(start) > maxDistanceSquared || !shot.loaded(next)) {
                return true; // it missed: out of reach (else jets that missed would fill the drone's projectile limit)
            }
            if (!shot.clear(at, next)) {
                return true; // flames stop at walls
            }
            at = next;
            if (particle != null && !particle.isBlank() && !particle.equalsIgnoreCase("NONE")) {
                shot.visuals().particle(shot.seenAt(at, steps), particle, 3, 0.1);
            }
            return false;
        }
    }
}
