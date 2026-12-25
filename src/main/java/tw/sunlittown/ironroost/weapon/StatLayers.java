package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Works out a unit's numbers from its layers, lowest first: built-in values, then the global
 * {@code unit-defaults} of config.yml, the weapon, the unit type, the group, and finally the levels, each
 * level starting from the one below it. A later layer replaces a value; nothing is added together. Values a
 * layer leaves out come from the layer before.
 *
 * <p>The weapon, type and group layers only set the {@link #STAT_KEYS}; every other number in them belongs to
 * a feature (a muzzle height, a splash rule) and is read by that feature. Level sections also keep any other
 * number as an extra ({@code splash-radius}, {@code heal}, {@code crit-chance} …).
 */
public final class StatLayers {

    /** One layer: a section of a file and where it is, for messages ({@code weapons/burst.yml}). */
    public record Layer(ConfigurationSection section, String where) {
    }

    /** The numbers any layer may set. */
    public static final Set<String> STAT_KEYS = Set.of("range", "damage", "cooldown-ticks", "max-targets", "accuracy",
            "max-ammo", "health", "scan-interval-ticks");

    /** The extras every layer may set, besides the five numbers every level has. */
    static final Set<String> EXTRA_STAT_KEYS = Set.of("max-ammo", "health", "scan-interval-ticks");

    /** Extras that count something, so they must be whole numbers. */
    private static final Set<String> WHOLE_EXTRAS = Set.of("max-ammo", "scan-interval-ticks");

    private static final Set<String> CORE = Set.of("range", "damage", "cooldown-ticks", "max-targets", "accuracy");

    /** The highest range any unit may have. A server-wide safety rule: no file can raise it. */
    public static final double MAX_RANGE = 64;

    private StatLayers() {
    }

    /** Applies the layers in order (lowest first) to the built-in values. Missing sections are skipped. */
    public static StatValues base(List<Layer> layers, List<String> problems) {
        StatValues v = StatValues.BUILT_IN;
        for (Layer layer : layers) {
            if (layer.section() != null) {
                v = apply(layer.section(), v, false, problems, layer.where());
            }
        }
        return v;
    }

    /**
     * Reads {@code levels.1}, {@code levels.2} … from a {@code levels} section, each starting from the level
     * below it and level 1 from {@code base}. Stops at the first missing number and reports any level after a
     * gap. Returns an empty list when there is no level 1.
     */
    public static List<StatValues> levels(ConfigurationSection levels, StatValues base, List<String> problems, String where) {
        List<StatValues> out = new ArrayList<>();
        if (levels == null) {
            return out;
        }
        StatValues v = base;
        for (int level = 1; levels.isConfigurationSection(String.valueOf(level)); level++) {
            v = apply(levels.getConfigurationSection(String.valueOf(level)), v, true, problems, where + ".levels." + level);
            out.add(v);
        }
        for (String key : levels.getKeys(false)) {
            // a long run of digits is no level either; it must not stop the whole file from loading
            long n = key.matches("\\d{1,9}") ? Long.parseLong(key) : -1;
            if (n < 1 || n > out.size()) {
                problems.add(where + ".levels." + key + ": levels must be numbered from 1 without gaps; this level was not read");
            }
        }
        return out;
    }

    /** One layer over {@code base}. {@code levelLayer} keeps every other number as an extra. */
    public static StatValues apply(ConfigurationSection s, StatValues base, boolean levelLayer, List<String> problems, String where) {
        for (String key : CORE) {
            if (s.contains(key, true) && !key.equals("damage") && !isNumber(s, key)) {
                ConfigProblems.error(problems, where + "." + key + ": '" + s.get(key) + "' is not a number; write a number such as "
                        + example(key));
            }
        }
        double range = number(s, "range", base.range(), problems, where);
        if (range <= 0) {
            problems.add(where + ".range: " + range + " must be above 0, using " + base.range());
            range = base.range();
        }
        if (range > MAX_RANGE) {
            problems.add(where + ".range: " + range + " is too large, at most " + (int) MAX_RANGE);
            range = MAX_RANGE;
        }

        Damage damage = damage(s, base, problems, where);
        int cooldown = ticks(s, "cooldown-ticks", base.cooldownTicks(), problems, where);
        int maxTargets = maxTargets(s, base, problems, where);
        double accuracy = number(s, "accuracy", base.accuracy(), problems, where);
        if (accuracy < 0 || accuracy > 1) {
            problems.add(where + ".accuracy: " + accuracy + " must be between 0 and 1 (1 = always hits)");
            accuracy = Math.max(0, Math.min(1, accuracy));
        }

        Map<String, Double> extra = new HashMap<>(base.extra());
        if (damage.max() > damage.min()) {
            extra.put("damage-max", damage.max());
        } else {
            extra.remove("damage-max");
        }
        if (damage.bonusRollChance() > 0) {
            extra.put("bonus-roll-chance", damage.bonusRollChance());
        } else {
            extra.remove("bonus-roll-chance");
        }
        readExtras(s, extra, levelLayer, problems, where);
        return new StatValues(range, damage.min(), damage.max(), damage.bonusRollChance(), cooldown, maxTargets, accuracy, extra);
    }

    private record Damage(double min, double max, double bonusRollChance) {
    }

    /** {@code damage}: a plain number, or min, max and bonus-roll-chance under it. */
    private static Damage damage(ConfigurationSection s, StatValues base, List<String> problems, String where) {
        double damage = base.damage(), damageMax = base.damageMax(), chance = base.bonusRollChance();
        if (s.isConfigurationSection("damage")) {
            // each of min, max and bonus-roll-chance this section leaves out comes from the layer below, like any value
            ConfigurationSection d = s.getConfigurationSection("damage");
            for (String key : List.of("min", "max", "bonus-roll-chance")) {
                if (d.contains(key, true) && !isNumber(d, key)) {
                    ConfigProblems.error(problems, where + ".damage." + key + ": '" + d.get(key)
                            + "' is not a number; write a number such as " + (key.equals("bonus-roll-chance") ? "0.5" : "4.5"));
                }
            }
            damage = notNegative(number(d, "min", base.damage(), problems, where + ".damage"), where + ".damage.min", problems);
            damageMax = number(d, "max", base.damageMax(), problems, where + ".damage");
            if (damageMax < damage) {
                if (d.contains("max", true)) {
                    problems.add(where + ".damage.max: " + damageMax + " is below min " + damage + ", using " + damage);
                }
                damageMax = damage;
            }
            chance = number(d, "bonus-roll-chance", base.bonusRollChance(), problems, where + ".damage");
            if (chance < 0 || chance > 1) {
                problems.add(where + ".damage.bonus-roll-chance: " + chance + " must be between 0 and 1, using 0");
                chance = 0;
            }
        } else if (s.contains("damage", true)) {
            if (!isNumber(s, "damage")) {
                ConfigProblems.error(problems, where + ".damage: '" + s.get("damage")
                        + "' is not a number; write a number such as 4.5, or min, max and bonus-roll-chance under it");
            } else {
                // a plain number is a fixed damage: it replaces a bonus roll from the layer below
                damage = notNegative(number(s, "damage", base.damage(), problems, where), where + ".damage", problems);
                damageMax = damage;
                chance = 0;
            }
        }
        return new Damage(damage, damageMax, chance);
    }

    /** {@code max-targets}, or {@code targeting.max-targets} when only that is written. */
    private static int maxTargets(ConfigurationSection s, StatValues base, List<String> problems, String where) {
        int maxTargets = whole(s, "max-targets", base.maxTargets(), problems, where);
        if (!s.contains("max-targets", true) && s.isConfigurationSection("targeting")
                && s.getConfigurationSection("targeting").contains("max-targets", true)) {
            ConfigurationSection t = s.getConfigurationSection("targeting");
            if (!isNumber(t, "max-targets")) {
                ConfigProblems.error(problems, where + ".targeting.max-targets: '" + t.get("max-targets")
                        + "' is not a number; write a number such as 1");
            }
            maxTargets = whole(t, "max-targets", base.maxTargets(), problems, where + ".targeting");
        }
        if (maxTargets <= 0) {
            problems.add(where + ".max-targets: " + maxTargets + " must be above 0, using " + base.maxTargets());
            maxTargets = base.maxTargets();
        }
        return maxTargets;
    }

    /** The numbers of {@code s} beyond the core ones, put over those already in {@code extra}. */
    private static void readExtras(ConfigurationSection s, Map<String, Double> extra, boolean levelLayer,
                                   List<String> problems, String where) {
        for (String key : s.getKeys(false)) {
            boolean wanted = levelLayer ? !CORE.contains(key) : EXTRA_STAT_KEYS.contains(key);
            // a section is a feature's own settings (a type's health: rules, for example), never a number
            if (!wanted || s.isConfigurationSection(key)) {
                continue;
            }
            if (isNumber(s, key)) {
                double v = s.getDouble(key);
                if (!Double.isFinite(v)) {
                    ConfigProblems.error(problems, where + "." + key + ": '" + s.get(key) + "' is not a usable number; write a plain number");
                    continue;
                }
                if (EXTRA_STAT_KEYS.contains(key) && v < 0) {
                    problems.add(where + "." + key + ": " + v + " can't be below 0, using "
                            + extra.getOrDefault(key, 0.0));
                    continue;
                }
                if ((WHOLE_EXTRAS.contains(key) || key.endsWith("-ticks")) && v != Math.rint(v)) {
                    problems.add(where + "." + key + ": " + v + " must be a whole number" + (key.endsWith("-ticks") ? " of ticks" : "")
                            + ", using " + Math.round(v));
                    v = Math.round(v);
                }
                extra.put(key, v);
            } else if (EXTRA_STAT_KEYS.contains(key)) {
                ConfigProblems.error(problems, where + "." + key + ": '" + s.get(key) + "' is not a number; write a number such as "
                        + example(key));
            }
        }
    }

    /** A count (max-targets): a whole number, or rounded with a warning. Not a number: {@code fallback}. */
    private static int whole(ConfigurationSection s, String key, int fallback, List<String> problems, String where) {
        double v = number(s, key, fallback, problems, where);
        if (v != Math.rint(v)) {
            problems.add(where + "." + key + ": " + v + " must be a whole number, using " + Math.round(v));
            v = Math.round(v);
        }
        return (int) Math.max(Integer.MIN_VALUE, Math.min(v, Integer.MAX_VALUE));
    }

    /** Damage below 0 means nothing; 0 is used, with a warning. */
    private static double notNegative(double v, String where, List<String> problems) {
        if (v < 0) {
            problems.add(where + ": " + v + " can't be below 0, using 0");
            return 0;
        }
        return v;
    }

    private static int ticks(ConfigurationSection s, String key, int fallback, List<String> problems, String where) {
        double v = number(s, key, fallback, problems, where);
        if (v != Math.rint(v)) {
            problems.add(where + "." + key + ": " + v + " must be a whole number of ticks (20 ticks = 1 second), using " + Math.round(v));
            v = Math.round(v);
        }
        if (v <= 0) {
            problems.add(where + "." + key + ": " + (long) v + " must be above 0, using " + fallback);
            return fallback;
        }
        return (int) Math.min(v, Integer.MAX_VALUE);
    }

    /** A number, or {@code fallback} when missing or not a number (reported above). NaN and infinity are errors. */
    private static double number(ConfigurationSection s, String key, double fallback, List<String> problems, String where) {
        if (!s.contains(key, true) || !isNumber(s, key)) {
            return fallback;
        }
        double v = s.getDouble(key);
        if (!Double.isFinite(v)) {
            ConfigProblems.error(problems, where + "." + key + ": '" + s.get(key) + "' is not a usable number; write a plain number, using " + fallback);
            return fallback;
        }
        return v;
    }

    private static boolean isNumber(ConfigurationSection s, String key) {
        return s.isDouble(key) || s.isInt(key) || s.isLong(key);
    }

    private static String example(String key) {
        return switch (key) {
            case "range" -> "16";
            case "cooldown-ticks", "scan-interval-ticks" -> "20";
            case "accuracy" -> "0.9";
            case "max-targets" -> "1";
            case "max-ammo" -> "256";
            case "health" -> "40";
            default -> "4.5";
        };
    }
}
