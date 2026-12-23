package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.Impact;

import java.util.UUID;

/**
 * What the rocket, the mortar and the homing missile share (plan 6.1): each action launches one projectile per
 * target, paid for once when it is launched, whatever it hits later. In the air the projectile explodes when it
 * comes within {@code hit-radius} of a living entity (never its owner or a drone), when a wall stands in its next step
 * (it explodes in front of the wall, not behind it), when its {@code flight-ticks} run out, or when its target dies and
 * {@code self-destruct} is on. Where it explodes, the blast checks the rules again for everyone it reaches, the aimed-at
 * target included ({@link Hits#blast}).
 *
 * <p>Its behaviour is rewritten from the rocket, mortar and F&amp;F missile drones of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
abstract class MissileWeapon implements DroneWeapon {

    /** Where the projectile is after one more tick, or null to explode where it is now. */
    abstract Location next(Flight f);

    /** True if the explosion hurts (the homing missile's {@code explosion: false} doesn't). */
    boolean hurts(DroneShot shot) {
        return true;
    }

    /** Called before each step; true ends the flight quietly, without exploding. */
    boolean fizzles(Flight f) {
        return false;
    }

    @Override
    public int fire(DroneShot shot) {
        int launched = 0;
        for (LivingEntity target : shot.targets()) {
            Flight f = new Flight(this, shot, target);
            if (shot.launch(f)) {
                shot.fired(); // a projectile is paid for once it is in the air

                launched++;
            }
        }
        if (launched > 0) {
            shot.shootEffect();
        }
        return launched;
    }

    /** One projectile in the air. */
    static final class Flight implements DroneShot.Projectile {
        final MissileWeapon weapon;
        final DroneShot shot;
        final LivingEntity target;
        final Location start;
        final Location aimedAt;
        /** Where the target stood when it left. */
        final Location feet;
        final int maxTicks;
        final double hitRadius;
        final boolean selfDestruct;
        final String trail;
        final Impact impact = new Impact(0);
        Location at;
        int tick;
        boolean exploded;

        Flight(MissileWeapon weapon, DroneShot shot, LivingEntity target) {
            this.weapon = weapon;
            this.shot = shot;
            this.target = target;
            this.start = shot.muzzle();
            this.at = start.clone();
            this.aimedAt = tw.sunlittown.ironroost.target.Aim.point(target);
            this.feet = target.getLocation().clone();
            String id = weapon.id();
            this.maxTicks = Math.max(1, (int) shot.number(id, "flight-ticks", 120));
            this.hitRadius = Math.max(0.1, shot.number(id, "hit-radius", 1));
            this.selfDestruct = shot.section(id).getBoolean("self-destruct", false);
            this.trail = shot.section(id).getString("trail-particle", "SMOKE");
        }

        public Location location() {
            return at.clone();
        }

        public boolean step() {
            if (weapon.fizzles(this)) {
                return true;
            }
            if (tick++ >= maxTicks || selfDestruct && (target.isDead() || !target.isValid())) {
                return explode();
            }
            Location next = weapon.next(this);
            if (next == null) {
                return explode();
            }
            if (!shot.loaded(next)) {
                return true; // never into an unloaded chunk: it ends quietly (plan 5.1)
            }
            if (!shot.clear(at, next)) {
                return explode(); // in front of the wall
            }
            at = next;
            if (trail != null && !trail.isBlank() && !trail.equalsIgnoreCase("NONE")) {
                shot.visuals().particle(shot.seenAt(at, tick), trail, 2, 0.05);
            }
            UUID owner = shot.owner() == null ? null : shot.owner().getUniqueId();
            for (LivingEntity e : shot.nearby(at, hitRadius)) {
                if (e instanceof ArmorStand || e.getUniqueId().equals(owner) || !Hits.near(e, at, hitRadius)) {
                    continue;
                }
                return explode();
            }
            return false;
        }

        boolean explode() {
            if (!exploded && impact.land()) {
                exploded = true;
                Hits.blast(shot, weapon.id(), at, target, impact, weapon.hurts(shot));
            }
            return true;
        }
    }
}
