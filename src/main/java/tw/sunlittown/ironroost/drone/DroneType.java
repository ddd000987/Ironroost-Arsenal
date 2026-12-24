package tw.sunlittown.ironroost.drone;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.Map;

/**
 * Everything about a drone type that isn't a number of a level: how it flies, looks and shoots, which targets its
 * type never picks, and what happens when it is destroyed. Read from the drone file laid over its weapon file
 * ({@link UnitTypeDef#settings()}); the numbers of each group and level are in {@code ResolvedStats}.
 *
 * @param stationary the drone stays where it was summoned (it still shoots)
 */
public record DroneType(UnitTypeDef def, Targeting targeting, Flight.Settings flight, TurretType.Effects effects,
                        String damageType, String headTexture, String headMaterial, String name,
                        boolean stationary, Map<String, List<Look>> looks) {

    /** How the drone looks at one level: the head it wears and the name above it (MiniMessage, empty = none). */
    public record Look(String headTexture, String headMaterial, String name) {
    }

    /**
     * How the drone looks at a level of a group: the type's {@code appearance:}, with each level's own
     * {@code appearance:} up to that one laid over it (a group the type doesn't have uses its default group).
     */
    public Look look(String group, int level) {
        List<Look> list = looks.get(group == null ? ResolvedStats.DEFAULT_GROUP : group);
        if (list == null) {
            list = looks.get(ResolvedStats.DEFAULT_GROUP);
        }
        if (list == null || list.isEmpty()) {
            return new Look(headTexture, headMaterial, name);
        }
        return list.get(Math.max(0, Math.min(level, list.size()) - 1));
    }

    /** The slowest and fastest a drone may fly by itself (blocks a second). */
    static final double MIN_SPEED = 1, MAX_SPEED = 28;

    /** How fast the drone flies wherever its owner sends it, and back (blocks a second). */
    public double speed(ResolvedStats stats) {
        double v = stats == null ? flight.speed() : stats.values().extra("flight-speed", flight.speed());
        return Math.max(MIN_SPEED, Math.min(MAX_SPEED, v));
    }

    public String id() {
        return def.id();
    }

    public String file() {
        return def.file();
    }

    /** Reads the type's own sections; anything wrong is reported and replaced by its default. */
    public static DroneType read(UnitTypeDef def, Targeting global, List<String> problems) {
        ConfigurationSection s = def.settings();
        String file = def.file();
        Targeting targeting = Targeting.read(s.getConfigurationSection("targeting"), global, problems, file);
        Flight.Settings flight = Flight.Settings.read(s.getConfigurationSection("flight"), problems, file);
        TurretType.Effects effects = TurretType.Effects.read(s.getConfigurationSection("effects"));
        ConfigurationSection look = s.getConfigurationSection("appearance");
        String texture = look == null ? "" : look.getString("head-texture", "");
        String material = look == null ? "PLAYER_HEAD" : look.getString("head-material", "PLAYER_HEAD");
        String name = look == null ? "" : look.getString("name", "");
        for (Map.Entry<String, List<tw.sunlittown.ironroost.weapon.StatValues>> g : def.groups().entrySet()) {
            for (tw.sunlittown.ironroost.weapon.StatValues v : g.getValue()) {
                double speed = v.extra("flight-speed", MIN_SPEED);
                if (speed < MIN_SPEED || speed > MAX_SPEED) {
                    problems.add(ConfigProblems.format(file, "groups." + g.getKey() + " flight-speed", speed,
                            "must be from " + (int) MIN_SPEED + " to " + (int) MAX_SPEED + " blocks a second; using the nearest"));
                }
            }
        }
        Look base = new Look(texture == null ? "" : texture, material, name == null ? "" : name);
        Map<String, List<Look>> looks = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, List<tw.sunlittown.ironroost.weapon.StatValues>> g : def.groups().entrySet()) {
            boolean whole = def.upgrades(g.getKey()) == null || def.upgrades(g.getKey()).tracks().contains(tw.sunlittown.ironroost.weapon.UpgradeTrack.LEVEL);
            ConfigurationSection lv = whole ? DronePrices.levelsSection(s, g.getKey()) : null;
            List<Look> list = new java.util.ArrayList<>();
            Look now = base;
            for (int level = 1; level <= g.getValue().size(); level++) {
                ConfigurationSection a = lv == null ? null : lv.getConfigurationSection(level + ".appearance");
                if (a != null) {
                    now = new Look(a.getString("head-texture", now.headTexture()), a.getString("head-material", now.headMaterial()),
                            a.getString("name", now.name()));
                }
                list.add(now);
            }
            looks.put(g.getKey(), List.copyOf(list));
        }
        return new DroneType(def, targeting, flight, effects, s.getString("damage-type", "minecraft:player_attack"),
                base.headTexture(), material, base.name(), s.getBoolean("stationary", false), Map.copyOf(looks));
    }
}
