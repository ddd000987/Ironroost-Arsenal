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
 * Turns the files in {@code drones/} into {@link UnitTypeDef}s: their numbers and what can be upgraded.
 *
 * <pre>
 * id: machine_gun
 * weapon: machine_gun
 * scan-interval-ticks: 10
 * groups:
 *   default:
 *     upgrades:
 *       range:
 *         1: {range: 16}
 *         2: {range: 20}
 * </pre>
 *
 * With {@code upgrades:} each thing is upgraded on its own ({@link Upgrades}); with {@code levels:} in its place the
 * drone goes up a level as a whole. Either one without groups is the default group. Each group stands on its own: a
 * {@code vip} group does not take levels from {@code default}.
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

        Map<String, List<StatValues>> groups = new LinkedHashMap<>();
        Map<String, Upgrades> upgrades = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigurationSection> g : groupSections(y, file, problems).entrySet()) {
            readGroup(y, file, g.getKey(), g.getValue(), typeBase, groups, upgrades, problems);
        }
        if (!groups.containsKey(ResolvedStats.DEFAULT_GROUP)) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "groups.default", null,
                    "is missing; add groups.default.levels.1 (or a plain levels.1), or groups.default.upgrades. This file is skipped"));
            return null;
        }
        return new UnitTypeDef(UnitKind.DRONE, id, file, weapon, groups, UnitTypes.merged(weapon, y), upgrades);
    }

    /** Every group by id with its section; plain levels or upgrades at the top of the file are the default group. */
    private static Map<String, ConfigurationSection> groupSections(YamlConfiguration y, String file, List<String> problems) {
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
        String plainKey = y.isConfigurationSection("upgrades") ? "upgrades" : "levels";
        if (y.isConfigurationSection(plainKey)) {
            if (groupSections.containsKey(ResolvedStats.DEFAULT_GROUP)) {
                ConfigProblems.error(problems, ConfigProblems.format(file, plainKey, null,
                        "and groups.default." + plainKey + " are both set; keep only one. The plain " + plainKey + " are ignored"));
            } else {
                groupSections.put(ResolvedStats.DEFAULT_GROUP, y);
            }
        }
        return groupSections;
    }

    /** Reads one group's upgrades (or levels) into {@code groups} and {@code upgrades}; a group with neither is skipped. */
    private static void readGroup(YamlConfiguration y, String file, String group, ConfigurationSection section,
                                  StatValues typeBase, Map<String, List<StatValues>> groups, Map<String, Upgrades> upgrades,
                                  List<String> problems) {
        boolean plain = section == y;
        String where = plain ? file : file + ".groups." + group;
        StatValues groupBase = plain ? typeBase : StatLayers.apply(section, typeBase, false, problems, where);
        ConfigurationSection single = section.getConfigurationSection("upgrades");
        if (single != null) {
            if (section.isConfigurationSection("levels")) {
                ConfigProblems.error(problems, where + ".levels: upgrades is set, too; keep only one. The levels are ignored");
            }
            Upgrades up = Upgrades.read(single, groupBase, problems, where + ".upgrades");
            if (up != null) {
                List<StatValues> all = new ArrayList<>();
                for (int level = 1; level <= up.max(); level++) {
                    int at = level;
                    all.add(up.values(t -> at));
                }
                groups.put(group, all);
                upgrades.put(group, up);
            }
            return;
        }
        List<StatValues> levels = StatLayers.levels(section.getConfigurationSection("levels"), groupBase, problems, where);
        if (levels.isEmpty()) {
            ConfigProblems.error(problems, ConfigProblems.format(file, plain ? "levels.1" : "groups." + group + ".levels.1",
                    null, "is missing; every group needs at least level 1. This group is skipped"));
            return;
        }
        groups.put(group, levels);
        upgrades.put(group, Upgrades.whole(section.getConfigurationSection("levels"), levels.size(), groupBase));
    }
}
