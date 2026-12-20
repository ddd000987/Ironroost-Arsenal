package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.combat.Hitscan;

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
    public int fire(DroneShot shot) {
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
