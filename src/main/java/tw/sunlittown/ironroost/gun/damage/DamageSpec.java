package tw.sunlittown.ironroost.gun.damage;

import tw.sunlittown.ironroost.gun.GunPart;
import tw.sunlittown.ironroost.gun.GunReader;

import java.util.EnumMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * A gun's {@code damage:} section (G02; WeaponMechanics' {@code Damage}, MIT, see NOTICE).
 *
 * @param base      damage of one bullet before anything else
 * @param zones     per hit zone, a multiplier that replaces config.yml's {@code guns.damage.zones} for this gun
 *                  (zones not listed use config.yml's)
 * @param armorWear durability taken from the armour piece over the zone hit (0 = none)
 * @param dropoff   distance in blocks → damage added from that distance on (usually negative), as WeaponMechanics'
 *                  {@code Dropoff: ["10 -1.66", ...]}: the entry at or below the distance flown counts
 * @param type      the server's damage type the hit is dealt as (kill messages, armour enchantments)
 */
public record DamageSpec(double base, Map<HitZone, Double> zones, int armorWear, NavigableMap<Double, Double> dropoff,
                         String type) {

    public static final String DEFAULT_TYPE = "minecraft:arrow";

    public static final DamageSpec DEFAULTS = new DamageSpec(5, Map.of(), 0, new TreeMap<>(), DEFAULT_TYPE);

    public DamageSpec {
        zones = Map.copyOf(zones);
        dropoff = java.util.Collections.unmodifiableNavigableMap(new TreeMap<>(dropoff));
    }

    /** Damage added at this distance (the dropoff entry at or below it), 0 before the first. */
    public double dropoffAt(double distance) {
        Map.Entry<Double, Double> e = dropoff.floorEntry(distance);
        return e == null ? 0 : e.getValue();
    }

    /** Reads {@code damage:} from each gun file ({@link tw.sunlittown.ironroost.gun.GunsCore#addPart}). */
    public static final GunPart<DamageSpec> PART = new GunPart<>() {
        public Class<DamageSpec> type() {
            return DamageSpec.class;
        }

        public DamageSpec read(GunReader in) {
            return DamageSpec.read(in);
        }
    };

    static DamageSpec read(GunReader in) {
        DamageSpec d = DEFAULTS;
        double base = in.number("damage.base", d.base, 0, 10_000);
        Map<HitZone, Double> zones = new EnumMap<>(HitZone.class);
        for (HitZone z : HitZone.values()) {
            String key = "damage." + z.configName();
            if (in.has(key)) {
                zones.put(z, in.number(key, 1, 0, 100));
            }
        }
        int wear = in.integer("damage.armor-wear", d.armorWear, 0, 10_000);
        TreeMap<Double, Double> dropoff = new TreeMap<>();
        for (String line : in.strings("damage.dropoff")) {
            String[] parts = line.trim().split("\\s+");
            Double at = parts.length == 2 ? number(parts[0]) : null;
            Double add = parts.length == 2 ? number(parts[1]) : null;
            if (at == null || add == null || at < 0) {
                in.warn("damage.dropoff", line, "must be '<blocks> <damage added>', for example '25 -3.3'; skipped");
            } else {
                dropoff.put(at, add);
            }
        }
        String type = in.string("damage.type", d.type).trim();
        if (type.isEmpty()) {
            type = DEFAULT_TYPE;
        }
        return new DamageSpec(base, zones, wear, dropoff, type);
    }

    private static Double number(String s) {
        try {
            double v = Double.parseDouble(s);
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
