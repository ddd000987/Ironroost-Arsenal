package tw.sunlittown.turrets.type;

import tw.sunlittown.ironroost.weapon.StatValues;

import java.util.HashMap;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * The numbers of one turret level, worked out from the weapon and the turret file (see
 * {@link tw.sunlittown.ironroost.weapon.StatLayers}). Keys a later feature needs but this class has no field for
 * (for example {@code heal} or {@code splash}) are kept in {@link #extra()}; so are a bonus damage roll's
 * {@code damage-max} and {@code bonus-roll-chance}.
 */
public record LevelStats(double range, double damage, int cooldownTicks, int maxTargets, double accuracy,
                         Map<String, Double> extra) {

    public static final LevelStats FALLBACK = of(StatValues.BUILT_IN);

    public double extra(String key, double fallback) {
        return extra.getOrDefault(key, fallback);
    }

    /** The same numbers as the shared {@link StatValues}. */
    public static LevelStats of(StatValues v) {
        Map<String, Double> extra = new HashMap<>(v.extra());
        if (v.damageMax() > v.damage()) {
            extra.put("damage-max", v.damageMax());
        }
        if (v.bonusRollChance() > 0) {
            extra.put("bonus-roll-chance", v.bonusRollChance());
        }
        return new LevelStats(v.range(), v.damage(), v.cooldownTicks(), v.maxTargets(), v.accuracy(), Map.copyOf(extra));
    }

    /** These numbers as the shared {@link StatValues} (the reverse of {@link #of}). */
    public StatValues values() {
        Map<String, Double> rest = new HashMap<>(extra);
        double max = rest.getOrDefault("damage-max", damage);
        double chance = rest.getOrDefault("bonus-roll-chance", 0.0);
        rest.remove("damage-max");
        rest.remove("bonus-roll-chance");
        return new StatValues(range, damage, Math.max(max, damage), chance, cooldownTicks, maxTargets, accuracy, rest);
    }

    /** The damage of one hit: {@link #damage()}, or a bonus roll when the weapon has one (see {@link StatValues#rollDamage}). */
    public double rollDamage(RandomGenerator random) {
        double chance = extra("bonus-roll-chance", 0);
        double max = extra("damage-max", damage);
        if (chance <= 0 || max <= damage) {
            return damage;
        }
        return values().rollDamage(random);
    }
}
