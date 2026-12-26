package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.combat.Hitscan;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.turrets.combat.SiegeAttack;

import java.util.List;
import java.util.random.RandomGenerator;

/** The drone side of the {@code hitscan} behavior (the machine gun): the shared {@link Hitscan}, as the burst turret fires it. */
public class HitscanWeapon implements DroneWeapon {

    static final String ID_HITSCAN = Hitscan.ID;

    @Override
    public String id() {
        return Hitscan.ID;
    }

    @Override
    public boolean firesAhead() {
        return true;
    }

    /** One shot where the pilot looks, up to {@code pilot.spread} degrees off: it stops at the first creature or block. */
    private int fireAhead(DroneShot shot) {
        double range = shot.values().range();
        Vector way = spread(shot.way(), BlastProjectile.setting(shot, "pilot", "spread", 0, 0, 45), shot.random());
        BulletHit hit = shot.ahead(way, range, 0);
        Location end = (hit == null ? shot.muzzle().toVector().add(way.clone().multiply(range)) : hit.point())
                .toLocation(shot.muzzle().getWorld());
        shot.shootEffect();
        shot.fired();
        shot.beam(end);
        if (hit == null) {
            shot.visuals().farParticle(end, "ELECTRIC_SPARK", 3, 0.05); // so that one can see how far it reaches
            return 0;
        }
        double damage = shot.values().rollDamage(shot.random());
        if (!hit.isEntity()) {
            shot.strikeBlock(hit, way, damage);
            return 0;
        }
        LivingEntity target = hit.entity();
        if (!shot.mayHit(target, end, SiegeAttack.Splash.VALID_TARGETS, target)) {
            return 0; // it still stopped the shot
        }
        DamageResult r = shot.shoot(target, damage, shot.muzzle());
        if (r.landed()) {
            shot.struckEffect(target);
        }
        hit(shot, target, r);
        return r.effective() ? 1 : 0;
    }

    /** {@code way} turned by up to {@code degrees} to any side. */
    static Vector spread(Vector way, double degrees, RandomGenerator random) {
        if (degrees <= 0) {
            return way;
        }
        Vector side = way.getCrossProduct(Math.abs(way.getY()) < 0.9 ? new Vector(0, 1, 0) : new Vector(1, 0, 0)).normalize();
        double off = Math.tan(Math.toRadians(degrees)) * Math.sqrt(random.nextDouble()), round = 2 * Math.PI * random.nextDouble();
        return way.clone().add(side.multiply(off)).rotateAroundNonUnitAxis(way, round).normalize();
    }

    @Override
    public int fire(DroneShot shot) {
        if (shot.way() != null) {
            return fireAhead(shot);
        }
        return Hitscan.fire(new Hitscan.Shot() {
            public List<LivingEntity> targets() { return shot.targets(); }
            public double accuracy() { return shot.values().accuracy(); }
            public RandomGenerator random() { return shot.random(); }
            public double rollDamage() { return shot.values().rollDamage(shot.random()); }
            public void shootEffect() { shot.shootEffect(); }
            public void beam(LivingEntity target, boolean hit) { shot.beam(target, hit); }
            public void fired() { shot.fired(); }
            public DamageResult strike(LivingEntity target, double damage) {
                DamageResult r = shot.strike(target, damage, shot.muzzle());
                hit(shot, target, r);
                return r;
            }
            public void miss(LivingEntity target) { }
        });
    }

    /** What else a hit the server really dealt does (nothing for the machine gun). */
    protected void hit(DroneShot shot, LivingEntity target, DamageResult r) {
    }
}
