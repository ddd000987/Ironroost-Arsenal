package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.core.UnitKind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Turns the files in {@code drones/} into {@link UnitTypeDef}s. Only their numbers so far: the drones
 * themselves (following, summoning, the controller) arrive in M07.
 *
 * <pre>
 * id: machine_gun
 * weapon: machine_gun
 * scan-interval-ticks: 10
 * wear-every-rounds: 20
 * groups:
 *   default:
 *     levels:
 *       1: {range: 16, max-ammo: 100, health: 40}
 * </pre>
 *
 * A plain {@code levels:} without groups is the default group. Each group stands on its own: a {@code vip}
 * group does not take levels from {@code default}.
 */
public final class DroneTypeLoader {

    private final Function<String, WeaponDef> weapons;
    private final Function<String, WeaponBehavior> behaviors;

    public DroneTypeLoader(Function<String, WeaponDef> weapons, Function<String, WeaponBehavior> behaviors) {
        this.weapons = weapons;
        this.behaviors = behaviors;
    }

    /**
     * @param globals config.yml's {@code unit-defaults} (may be null)
     */
    public Map<String, UnitTypeDef> load(Map<String, YamlConfiguration> files, ConfigurationSection globals,
                                         List<String> problems) {
        Map<String, UnitTypeDef> out = new LinkedHashMap<>();
        for (Map.Entry<String, YamlConfiguration> e : files.entrySet()) {
            String file = "drones/" + e.getKey();
            YamlConfiguration y = e.getValue();
            if (!y.getBoolean("enabled", true)) {
                continue;
            }
            UnitTypeDef t = read(y, file, globals, problems);
            if (t == null) {
                continue;
            }
            if (out.containsKey(t.id())) {
                ConfigProblems.error(problems, ConfigProblems.format(file, "id", t.id(),
                        "is already used by " + out.get(t.id()).file() + "; give one of them another id. This file is skipped"));
                continue;
            }
            out.put(t.id(), t);
        }
        return out;
    }

    UnitTypeDef read(YamlConfiguration y, String file, ConfigurationSection globals, List<String> problems) {
        String id = y.getString("id", "").trim().toLowerCase(Locale.ROOT);
        if (!WeaponLoader.ID.matcher(id).matches()) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "id", id,
                    "may only use lowercase letters, digits, _ and - (1 to 32 characters); this file is skipped"));
            return null;
        }
        WeaponDef weapon = UnitTypes.weapon(y, file, UnitKind.DRONE, weapons, behaviors, problems);
        if (weapon == null) {
            return null;
        }
        StatValues typeBase = StatLayers.base(List.of(
                new StatLayers.Layer(globals, "config.yml unit-defaults"),
                new StatLayers.Layer(weapon.section(), weapon.file())), new ArrayList<>());
        typeBase = StatLayers.apply(y, typeBase, false, problems, file);

        Map<String, ConfigurationSection> groupSections = new LinkedHashMap<>();
        ConfigurationSection gs = y.getConfigurationSection("groups");
        if (gs != null) {
            for (String g : gs.getKeys(false)) {
                String gid = g.toLowerCase(Locale.ROOT);
                if (!gs.isConfigurationSection(g) || !WeaponLoader.ID.matcher(gid).matches()) {
                    ConfigProblems.error(problems, ConfigProblems.format(file, "groups." + g, null,
                            "must be a section named with lowercase letters, digits, _ and -; this group is skipped"));
                    continue;
                }
                groupSections.put(gid, gs.getConfigurationSection(g));
            }
        }
        if (y.isConfigurationSection("levels")) {
            if (groupSections.containsKey(ResolvedStats.DEFAULT_GROUP)) {
                ConfigProblems.error(problems, ConfigProblems.format(file, "levels", null,
                        "and groups.default.levels are both set; keep only one. The plain levels are ignored"));
            } else {
                groupSections.put(ResolvedStats.DEFAULT_GROUP, y);
            }
        }
        Map<String, List<StatValues>> groups = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigurationSection> g : groupSections.entrySet()) {
            boolean plain = g.getValue() == y;
            String where = plain ? file : file + ".groups." + g.getKey();
            StatValues groupBase = plain ? typeBase : StatLayers.apply(g.getValue(), typeBase, false, problems, where);
            List<StatValues> levels = StatLayers.levels(g.getValue().getConfigurationSection("levels"), groupBase, problems, where);
            if (levels.isEmpty()) {
                ConfigProblems.error(problems, ConfigProblems.format(file, plain ? "levels.1" : "groups." + g.getKey() + ".levels.1",
                        null, "is missing; every group needs at least level 1. This group is skipped"));
                continue;
            }
            groups.put(g.getKey(), levels);
        }
        if (!groups.containsKey(ResolvedStats.DEFAULT_GROUP)) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "groups.default", null,
                    "is missing; add groups.default.levels.1 (or a plain levels.1). This file is skipped"));
            return null;
        }
        return new UnitTypeDef(UnitKind.DRONE, id, file, weapon, groups, UnitTypes.merged(weapon, y));
    }
}
