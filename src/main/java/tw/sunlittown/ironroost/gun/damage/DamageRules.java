package tw.sunlittown.ironroost.gun.damage;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.gun.GunSituation;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * config.yml {@code guns.damage:}: the rules every gun's bullets follow (WeaponMechanics' {@code Damage_Modifiers},
 * MIT, see NOTICE). A hit's rate is its zone's multiplier plus the target's movement additions (a running target is
 * not braced: +5 %), kept between {@code min-rate} and {@code max-rate}; the damage is (base + dropoff) × rate.
 * <p>
 * WeaponMechanics' armour additions ({@code Per_Armor_Point}, enchantments) are left out on purpose: Ironroost-Arsenal deals
 * bullets through the server's own damage, which already lowers it by armour and protection enchantments, so taking
 * armour off here as well would count it twice.
 */
public record DamageRules(double minRate, double maxRate, Map<HitZone, Double> zones,
                          Map<GunSituation, Double> movement) {

    /** The situations of a target that change the damage it takes. */
    public static final Set<GunSituation> MOVEMENT = Set.of(GunSituation.SNEAKING, GunSituation.WALKING,
            GunSituation.SWIMMING, GunSituation.SPRINTING, GunSituation.IN_MIDAIR);

    public static final DamageRules DEFAULTS = new DamageRules(0, 3,
            Map.of(HitZone.HEAD, 1.5, HitZone.BODY, 1.0, HitZone.ARMS, 0.8, HitZone.LEGS, 0.8, HitZone.FEET, 0.5),
            Map.of(GunSituation.SNEAKING, -0.05, GunSituation.WALKING, 0.0, GunSituation.SWIMMING, 0.05,
                    GunSituation.SPRINTING, 0.05, GunSituation.IN_MIDAIR, 0.05));

    public DamageRules {
        zones = Map.copyOf(zones);
        movement = Map.copyOf(movement);
    }

    /** The zone multiplier of {@code gun} where it sets one, otherwise these rules'. */
    public double zone(DamageSpec gun, HitZone zone) {
        Double own = gun.zones().get(zone);
        return own != null ? own : zones.getOrDefault(zone, 1.0);
    }

    public static DamageRules read(ConfigurationSection s, List<String> problems) {
        DamageRules d = DEFAULTS;
        if (s == null) {
            return d;
        }
        double min = number(s, "min-rate", d.minRate, 0, 100, problems);
        double max = number(s, "max-rate", d.maxRate, 0, 100, problems);
        if (max < min) {
            problems.add(ConfigProblems.format("config.yml", "guns.damage.max-rate", max,
                    "must not be below min-rate; using " + min));
            max = min;
        }
        Map<HitZone, Double> zones = new EnumMap<>(d.zones);
        for (HitZone z : HitZone.values()) {
            zones.put(z, number(s, "zones." + z.configName(), zones.getOrDefault(z, 1.0), 0, 100, problems));
        }
        Map<GunSituation, Double> movement = new EnumMap<>(GunSituation.class);
        movement.putAll(d.movement);
        for (GunSituation g : MOVEMENT) {
            movement.put(g, number(s, "moving-targets." + g.configName(), movement.getOrDefault(g, 0.0), -10, 10, problems));
        }
        return new DamageRules(min, max, zones, movement);
    }

    private static double number(ConfigurationSection s, String path, double def, double min, double max,
                                 List<String> problems) {
        Object v = s.get(path);
        if (v == null) {
            return def;
        }
        if (v instanceof Number n && Double.isFinite(n.doubleValue()) && n.doubleValue() >= min && n.doubleValue() <= max) {
            return n.doubleValue();
        }
        problems.add(ConfigProblems.format("config.yml", "guns.damage." + path, v,
                "must be a number from " + min + " to " + max + "; using " + def));
        return def;
    }
}
