package com.example.irtest;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;

/** A drone weapon of another plugin: one small spark at the first target, paid for by Ironroost through fired(). */
public final class SparklerWeapon implements DroneWeapon {

    int fires;

    @Override
    public String id() {
        return "sparkler";
    }

    @Override
    public int fire(DroneShot shot) {
        fires++;
        if (shot.targets().isEmpty()) {
            return 0;
        }
        LivingEntity target = shot.targets().getFirst();
        shot.fired();
        shot.strike(target, shot.number("sparkler", "spark-damage", 1.0), shot.muzzle());
        return 1;
    }
}
