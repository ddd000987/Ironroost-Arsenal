package tw.sunlittown.ironroost.weapon;

import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * The numbers of one level after every layer is applied (see {@link StatLayers}).
 *
 * @param damage          the damage of a hit; with a bonus roll, the lowest damage
 * @param damageMax       the highest damage a bonus roll can give (equal to {@code damage} without one)
 * @param bonusRollChance the chance (0 to 1) that a hit rolls between {@code damage} and {@code damageMax};
 *                        BattleDrones' old {@code chance}. It is not a hit chance: {@code accuracy} is.
 * @param extra           every other number: {@code max-ammo}, {@code health}, {@code splash-radius}, …
 */
public record StatValues(double range, double damage, double damageMax, double bonusRollChance, int cooldownTicks,
                         int maxTargets, double accuracy, Map<String, Double> extra) {

    /** Used when no layer sets a value. The same numbers SunlitTurrets used for a level that set nothing. */
    public static final StatValues BUILT_IN = new StatValues(10, 3, 3, 0, 20, 1, 1.0, Map.of());

    public StatValues {
        extra = Map.copyOf(extra);
    }

    public double extra(String key, double fallback) {
        return extra.getOrDefault(key, fallback);
    }

    /**
     * The damage of one hit. Without a bonus roll this is {@code damage} and uses no random number, so a
     * weapon with a plain damage number behaves exactly as before. With one, it works like BattleDrones: the
     * hit does {@code damage}, and with {@code bonusRollChance} it does a random amount up to {@code damageMax}.
     */
    public double rollDamage(RandomGenerator random) {
        if (bonusRollChance <= 0 || damageMax <= damage) {
            return damage;
        }
        if (random.nextDouble() >= bonusRollChance) {
            return damage;
        }
        return damage + random.nextDouble() * (damageMax - damage);
    }
}
