package tw.sunlittown.ironroost.drone;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;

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
                        int hitDamage, boolean stationary) {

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
        return new DroneType(def, targeting, flight, effects, s.getString("damage-type", "minecraft:player_attack"),
                texture == null ? "" : texture, material, name == null ? "" : name, dead, hit, s.getBoolean("stationary", false));
    }
}
