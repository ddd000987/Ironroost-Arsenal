package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.type.TurretType;

/** Deals turret damage to an entity, and heals friends of healing turrets. */
public interface Damager {

    /** Deals damage as the given damage type (e.g. "minecraft:arrow"), coming from a point. */
    void damage(LivingEntity target, double amount, TurretType type, Location from, String damageType);

    /** Deals damage as the type's own damage type. */
    default void damage(LivingEntity target, double amount, TurretType type, Location from) {
        damage(target, amount, type, from, type.damageType());
    }

    /** Heals up to the entity's max health. Returns how much it really healed. */
    double heal(LivingEntity target, double amount);
}
