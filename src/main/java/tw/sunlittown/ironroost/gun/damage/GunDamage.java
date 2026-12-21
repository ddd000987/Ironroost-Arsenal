package tw.sunlittown.ironroost.gun.damage;

import tw.sunlittown.ironroost.gun.GunSituation;

import java.util.Map;
import java.util.Set;

/**
 * The damage of one bullet hit (WeaponMechanics' {@code WeaponDamageEntityEvent#getFinalDamage}, MIT, see NOTICE):
 * (base + dropoff at the distance flown) × rate, the rate being the zone's multiplier plus the target's movement
 * additions, kept within the rules' min and max. Never negative. Pure maths.
 */
public final class GunDamage {

    private GunDamage() {
    }

    /**
     * @param distance blocks the bullet flew before it hit
     * @param target   what the target is doing (only {@link DamageRules#MOVEMENT} counts)
     */
    public static double of(DamageSpec gun, DamageRules rules, HitZone zone, double distance, Set<GunSituation> target) {
        double damage = gun.base() + gun.dropoffAt(distance);
        double rate = rules.zone(gun, zone);
        for (Map.Entry<GunSituation, Double> m : rules.movement().entrySet()) {
            if (target.contains(m.getKey())) {
                rate += m.getValue();
            }
        }
        rate = Math.max(rules.minRate(), Math.min(rules.maxRate(), rate));
        return Math.max(0, damage * rate);
    }

    /** The armour slot over a zone: helmet for the head, chestplate for body and arms, leggings, boots. */
    public static String armorSlot(HitZone zone) {
        return switch (zone) {
            case HEAD -> "HEAD";
            case BODY, ARMS -> "CHEST";
            case LEGS -> "LEGS";
            case FEET -> "FEET";
        };
    }

    /**
     * True if an armour piece loses durability this hit (WeaponMechanics' {@code DamageUtil#damage}: the vanilla chance
     * {@code 0.6 + 0.4 / (unbreaking + 1)}).
     */
    public static boolean wears(int unbreakingLevel, double roll) {
        return roll < 0.6 + 0.4 / (Math.max(0, unbreakingLevel) + 1);
    }
}
