package tw.sunlittown.ironroost.gun.shoot;

import tw.sunlittown.ironroost.gun.GunReader;
import tw.sunlittown.ironroost.gun.GunSituation;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * The {@code shoot.spread:} section: how far shots stray from where the player looks (WeaponMechanics' {@code Spread}
 * and {@code Modify_Spread_When}, MIT, see NOTICE). {@code base} is in WeaponMechanics' units (3.9 means each axis of
 * the direction may move by up to 0.039); each situation that is true multiplies it (0.5 halves it, 1.5 adds half).
 *
 * @param base       the spread standing still
 * @param multipliers per situation (sneaking, zooming, in-midair, walking, sprinting, standing, swimming, riding,
 *                   gliding); a situation not listed changes nothing
 */
public record SpreadSpec(double base, Map<GunSituation, Double> multipliers) {

    /** The situations a spread section may name (the rest of {@link GunSituation} don't move a shot). */
    public static final Set<GunSituation> SITUATIONS = Set.of(GunSituation.SNEAKING, GunSituation.ZOOMING,
            GunSituation.IN_MIDAIR, GunSituation.WALKING, GunSituation.SPRINTING, GunSituation.STANDING,
            GunSituation.SWIMMING, GunSituation.RIDING, GunSituation.GLIDING);

    public static final SpreadSpec NONE = new SpreadSpec(0, Map.of());

    public SpreadSpec {
        multipliers = Map.copyOf(multipliers);
    }

    /** The spread (already divided by 100, as WeaponMechanics does) for a player in these situations; never negative. */
    public double spreadFor(Set<GunSituation> now) {
        double s = base;
        for (Map.Entry<GunSituation, Double> m : multipliers.entrySet()) {
            if (now.contains(m.getKey())) {
                s *= m.getValue();
            }
        }
        return Math.max(0, s) / 100.0;
    }

    static SpreadSpec read(GunReader in, String path) {
        if (!in.has(path)) {
            return NONE;
        }
        double base = in.number(path + ".base", 0, 0, 100);
        Map<GunSituation, Double> m = new EnumMap<>(GunSituation.class);
        for (GunSituation g : SITUATIONS) {
            String key = path + "." + g.configName();
            if (in.has(key)) {
                m.put(g, in.number(key, 1, 0, 100));
            }
        }
        return new SpreadSpec(base, m);
    }
}
