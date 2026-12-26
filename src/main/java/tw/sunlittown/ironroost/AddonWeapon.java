package tw.sunlittown.ironroost;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon;
import tw.sunlittown.ironroost.api.weapon.WeaponShot;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;

import java.util.List;
import java.util.UUID;

/**
 * Another plugin's {@link CustomDroneWeapon} as one of Ironroost-Arsenal's own drone weapons: the public API's small view of
 * a shot over the internal one, so an addon never depends on Ironroost-Arsenal's internal classes.
 */
final class AddonWeapon implements DroneWeapon {

    private final CustomDroneWeapon weapon;
    private final String id;

    AddonWeapon(String id, CustomDroneWeapon weapon) {
        this.id = id;
        this.weapon = weapon;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public int fire(DroneShot shot) {
        return weapon.fire(new Shot(shot, id));
    }

    /** What the addon sees of one shot. */
    private record Shot(DroneShot inner, String weaponId) implements WeaponShot {
        public UUID droneId() { return inner.unitId(); }
        public Player owner() { return inner.owner(); }
        public String droneType() { return inner.typeId(); }
        public int level() { return inner.level(); }
        public Location muzzle() { return inner.muzzle().clone(); }
        public List<LivingEntity> targets() { return List.copyOf(inner.targets()); }
        public double rollDamage() { return inner.values().rollDamage(inner.random()); }
        public double number(String key, double fallback) { return inner.number(weaponId, key, fallback); }
        public void fired() { inner.fired(); }
        public boolean strike(LivingEntity target, double damage) {
            // the hit may come long after the shot: the target may have walked to where it can't be hurt since
            return target != null && inner.stillTarget(target, target.getLocation()) && inner.strike(target, damage, inner.muzzle()).landed();
        }
        public double heal(LivingEntity target, double amount) { return inner.heal(target, amount); }
        public boolean current() { return inner.current(); }
        public void shootEffect() { inner.shootEffect(); }
        public void beam(LivingEntity target, boolean hit) { inner.beam(target, hit); }
    }
}
