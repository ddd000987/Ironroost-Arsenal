package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.type.TurretType;

/** Deals turret damage to an entity, and heals friends of healing turrets. */
public interface Damager {

    /**
     * Deals damage as the given damage type (e.g. "minecraft:arrow"), coming from a point, and says what became of it:
     * dealt, killed, cancelled by another plugin, or unknown when the server sent no damage event.
     */
    tw.sunlittown.ironroost.combat.DamageResult damage(LivingEntity target, double amount, TurretType type, Location from,
                                                       String damageType);

    /** Deals damage as the type's own damage type. */
    default tw.sunlittown.ironroost.combat.DamageResult damage(LivingEntity target, double amount, TurretType type, Location from) {
        return damage(target, amount, type, from, type.damageType());
    }

    /**
     * Deals damage in a player's name (a drone's owner, plan 7.3): the player is the attacker the server, protection
     * plugins, kills and on-hit enchantments see. Says what became of it like {@link #damage}.
     */
    default tw.sunlittown.ironroost.combat.DamageResult damageBy(LivingEntity target, double amount,
                                                                 org.bukkit.entity.Player attacker, Location from,
                                                                 String damageType) {
        return tw.sunlittown.ironroost.combat.DamageResult.UNKNOWN;
    }

    /** Heals up to the entity's max health. Returns how much it really healed. */
    double heal(LivingEntity target, double amount);
}
