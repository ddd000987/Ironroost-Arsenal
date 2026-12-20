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
 * @param hitDamage  health one hit from a player takes off (BattleDrones: 1)
 */
public record DroneType(UnitTypeDef def, Targeting targeting, Flight.Params flight, TurretType.Effects effects,
                        String damageType, String headTexture, String headMaterial, String name, Dead dead,
                        int hitDamage, boolean stationary, Map<String, List<Look>> looks) {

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

    /**
     * What happens when the drone is destroyed (by hits or by wear).
     *
     * @param setLevel the level it drops to (0 = keeps its level)
     * @param unlocked false = it must be unlocked again
     * @param keepAmmo false = the rounds in it are lost
     */
    public record Dead(int setLevel, boolean unlocked, boolean keepAmmo) {
        public static final Dead DEFAULTS = new Dead(1, false, false);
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
        Flight.Params flight = Flight.Params.read(s.getConfigurationSection("flight"), problems, file);
        TurretType.Effects effects = TurretType.Effects.read(s.getConfigurationSection("effects"));
        ConfigurationSection look = s.getConfigurationSection("appearance");
        String texture = look == null ? "" : look.getString("head-texture", "");
        String material = look == null ? "PLAYER_HEAD" : look.getString("head-material", "PLAYER_HEAD");
        String name = look == null ? "" : look.getString("name", "");
        ConfigurationSection d = s.getConfigurationSection("dead");
        Dead dead = d == null ? Dead.DEFAULTS : new Dead(Math.max(0, d.getInt("set-level", 1)), d.getBoolean("unlocked", false),
                d.getBoolean("keep-ammo", false));
        int hit = s.getInt("hit-damage", 1);
        if (hit < 0) {
            problems.add(ConfigProblems.format(file, "hit-damage", hit, "can't be negative; using 1"));
            hit = 1;
        }
        Look base = new Look(texture == null ? "" : texture, material, name == null ? "" : name);
        Map<String, List<Look>> looks = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, List<tw.sunlittown.ironroost.weapon.StatValues>> g : def.groups().entrySet()) {
            ConfigurationSection lv = DronePrices.levelsSection(s, g.getKey());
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
                base.headTexture(), material, base.name(), dead, hit, s.getBoolean("stationary", false), Map.copyOf(looks));
    }
}
