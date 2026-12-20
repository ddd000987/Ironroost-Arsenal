package tw.sunlittown.ironroost.drone.weapon;

import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.weapon.WeaponBehavior;
import tw.sunlittown.ironroost.weapon.WeaponRegistry;

import java.util.Set;

/** Registers the drone weapons: drone sides of shared behaviors, and the behaviors only drones carry. */
public final class DroneWeapons {

    private DroneWeapons() {
    }

    /** A behavior only drones carry. */
    private record DroneOnly(String id) implements WeaponBehavior {
        public Set<UnitKind> kinds() { return Set.of(UnitKind.DRONE); }
    }

    /** Call once, after the turret behaviors are registered (hitscan and healing must be there). */
    public static void registerAll(WeaponRegistry registry) {
        registry.attach(HitscanWeapon.ID_HITSCAN, UnitKind.DRONE, new HitscanWeapon());
        registry.attach(HealingWeapon.ID, UnitKind.DRONE, new HealingWeapon());
        for (DroneWeapon w : new DroneWeapon[]{new LaserWeapon(), new FlamethrowerWeapon(), new LightningWeapon(),
                new RocketWeapon(), new MortarWeapon(), new HomingMissileWeapon(), new ShieldWeapon(), new TeleportWeapon()}) {
            registry.registerBehavior(new DroneOnly(w.id()));
            registry.attach(w.id(), UnitKind.DRONE, w);
        }
    }
}
