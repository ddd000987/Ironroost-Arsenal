package com.example.irtest;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon;
import tw.sunlittown.ironroost.api.weapon.WeaponShot;

/** A drone weapon of another plugin: one small spark at the first target, paid for by Ironroost-Arsenal through fired(). */
public final class SparklerWeapon implements CustomDroneWeapon {

    int fires;

    @Override
    public String id() {
        return "sparkler";
    }

    @Override
    public int fire(WeaponShot shot) {
        fires++;
        if (shot.targets().isEmpty()) {
            return 0;
        }
        LivingEntity target = shot.targets().getFirst();
        shot.fired();
        shot.strike(target, shot.number("spark-damage", 1.0));
        return 1;
    }
}
