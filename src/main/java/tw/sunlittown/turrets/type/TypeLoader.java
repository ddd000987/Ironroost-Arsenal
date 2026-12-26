package tw.sunlittown.turrets.type;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.weapon.StatLayers;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.ironroost.weapon.UnitTypes;
import tw.sunlittown.ironroost.weapon.WeaponBehavior;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.ironroost.weapon.WeaponLoader;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Turns the files in {@code turrets/} into {@link TurretType}s, listing every problem it finds. Each file names a
 * weapon ({@code weapon: <id>}); its numbers come from the layers of {@link StatLayers}: built-in values, config.yml
 * {@code unit-defaults}, the weapon, the turret file's own top level, then each level starting from the one below.
 */
public final class TypeLoader {

    private final Predicate<String> blockExists;
    private final Function<String, WeaponDef> weapons;
    private final Function<String, WeaponBehavior> behaviors;
    private final ConfigurationSection globals;

    /**
     * @param globals config.yml's {@code unit-defaults} (may be null)
     */
    public TypeLoader(Predicate<String> blockExists, Function<String, WeaponDef> weapons,
                      Function<String, WeaponBehavior> behaviors, ConfigurationSection globals) {
        this.blockExists = blockExists;
        this.weapons = weapons;
        this.behaviors = behaviors;
        this.globals = globals;
    }

    public Map<String, TurretType> load(Map<String, YamlConfiguration> files, Targeting globalTargeting,
                                        List<String> problems) {
        Map<String, TurretType> out = new LinkedHashMap<>();
        Set<String> blocksUsed = new LinkedHashSet<>();
        for (Map.Entry<String, YamlConfiguration> e : files.entrySet()) {
            String where = "turrets/" + e.getKey();
            YamlConfiguration y = e.getValue();
            if (!y.getBoolean("enabled", true)) {
                continue;
            }
            TurretType t = read(y, globalTargeting, problems, where);
            if (t == null) {
                continue;
            }
            if (out.containsKey(t.id())) {
                ConfigProblems.error(problems, where + ": id '" + t.id() + "' is used by another file too; give one of them another id. This file is skipped");
                continue;
            }
            if (!blocksUsed.add(t.block())) {
                problems.add(where + ": block " + t.block() + " is used by another turret type too; both work, but the block can't tell them apart, so consider changing one");
            }
            out.put(t.id(), t);
        }
        return out;
    }

    TurretType read(YamlConfiguration file, Targeting globalTargeting, List<String> problems, String where) {
        String id = file.getString("id", "").trim().toLowerCase(Locale.ROOT);
        if (!WeaponLoader.ID.matcher(id).matches()) {
            ConfigProblems.error(problems, where + ": id '" + id + "' may only use lowercase letters, digits, _ and - (1 to 32 characters); this file is skipped");
            return null;
        }
        String block = file.getString("block", "LODESTONE").trim().toUpperCase(Locale.ROOT);
        if (!blockExists.test(block)) {
            ConfigProblems.error(problems, where + ": block '" + block + "' is not a placeable block (use a block name such as LODESTONE); this file is skipped");
            return null;
        }
        if (file.contains("attack", true) && !file.contains("weapon", true)) {
            ConfigProblems.error(problems, ConfigProblems.format(where, "attack", file.getString("attack"),
                    "is the old way to choose how a turret fires; write weapon: <id> with a weapon from weapons/. This file is skipped"));
            return null;
        }
        WeaponDef weapon = UnitTypes.weapon(file, where, UnitKind.TURRET, weapons, behaviors, problems);
        if (weapon == null) {
            return null;
        }
        String attack = weapon.behavior();
        // the weapon's file under the turret file: every feature below reads from this
        ConfigurationSection y = UnitTypes.merged(weapon, file);

        ConfigurationSection d = y.getConfigurationSection("defaults");
        if (d == null) {
            d = y.createSection("defaults");
        }
        List<Priority> allowed = allowedPriorities(y, problems, where);
        Priority defaultPriority = Priority.parse(d.getString("priority"), allowed.getFirst());
        if (!allowed.contains(defaultPriority)) {
            problems.add(where + ".defaults.priority: " + defaultPriority + " is not in allowed-priorities, using " + allowed.getFirst());
            defaultPriority = allowed.getFirst();
        }
        TargetSettings defaults = new TargetSettings(d.getBoolean("enabled", true), defaultTargets(d), defaultPriority);

        List<LevelStats> levels = levels(file, weapon, problems, where);

        ConfigurationSection ef = y.getConfigurationSection("effects");
        if (ef == null) {
            ef = y.createSection("effects");
        }
        TurretType.Effects effects = TurretType.Effects.read(ef);

        String permission = y.getString("permission", "");
        if (permission == null || permission.isBlank()) {
            permission = tw.sunlittown.turrets.TurretService.PERM_PLACE_TYPE + id;
        }
        String itemModel = y.getString("item-model", "");
        double muzzle = y.getDouble("muzzle-height", 1.2);
        if (!(muzzle >= 1.05 && muzzle <= 3)) { // nor NaN
            problems.add(where + ".muzzle-height: " + muzzle + " must be between 1.05 and 3 (from the bottom of the block, above the turret block itself)");
            muzzle = Double.isNaN(muzzle) ? 1.2 : Math.max(1.05, Math.min(3, muzzle));
        }

        return new TurretType(
                id,
                blankIfUnset(y.getString("display-name", "")),
                y.isList("lore") ? List.copyOf(y.getStringList("lore")) : null,
                block,
                itemModel == null || itemModel.isBlank() ? null : itemModel.trim(),
                attack,
                weapon,
                permission.trim(),
                defaults,
                Set.copyOf(playerCanChange(y)),
                List.copyOf(allowed),
                muzzle,
                tw.sunlittown.turrets.config.Merge.clamp(y, "aim-up-degrees", 90, 0, 90, problems, where),
                tw.sunlittown.turrets.config.Merge.clamp(y, "aim-down-degrees", 90, 0, 90, problems, where),
                Targeting.read(y.getConfigurationSection("targeting"), globalTargeting, problems, where),
                List.copyOf(levels),
                effects,
                y.getString("damage-type", "minecraft:arrow"),
                y);
    }

    /** {@code defaults.targets}: what a newly placed turret shoots at. Only monsters unless the file says otherwise. */
    private static Map<TargetCategory, Boolean> defaultTargets(ConfigurationSection d) {
        Map<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
        ConfigurationSection dt = d.getConfigurationSection("targets");
        for (TargetCategory c : TargetCategory.values()) {
            targets.put(c, dt != null ? dt.getBoolean(c.key(), c == TargetCategory.MONSTERS) : c == TargetCategory.MONSTERS);
        }
        return targets;
    }

    /** {@code allowed-priorities}; all of them when none is written. */
    private static List<Priority> allowedPriorities(ConfigurationSection y, List<String> problems, String where) {
        List<Priority> allowed = new ArrayList<>();
        for (String p : y.getStringList("allowed-priorities")) {
            Priority parsed = Priority.parse(p, null);
            if (parsed == null) {
                problems.add(where + ".allowed-priorities: '" + p + "' is not CLOSEST/FARTHEST/LOWEST_HEALTH/HIGHEST_HEALTH");
            } else if (!allowed.contains(parsed)) {
                allowed.add(parsed);
            }
        }
        if (allowed.isEmpty()) {
            allowed.addAll(List.of(Priority.values()));
        }
        return allowed;
    }

    /** The options {@code player-can-change} doesn't switch off. */
    private static Set<String> playerCanChange(ConfigurationSection y) {
        Set<String> canChange = new LinkedHashSet<>();
        ConfigurationSection pc = y.getConfigurationSection("player-can-change");
        for (String key : TurretType.OPTION_KEYS) {
            if (pc == null || pc.getBoolean(key, true)) {
                canChange.add(key);
            }
        }
        return canChange;
    }

    /** The numbers of every level: the defaults, the weapon, the turret's own file, then its levels. */
    private List<LevelStats> levels(YamlConfiguration file, WeaponDef weapon, List<String> problems, String where) {
        // the weapon's own numbers were checked when weapons/ was read; only the turret's are reported here
        StatValues base = StatLayers.base(List.of(
                new StatLayers.Layer(globals, "config.yml unit-defaults"),
                new StatLayers.Layer(weapon.section(), weapon.file())), new ArrayList<>());
        base = StatLayers.apply(file, base, false, problems, where);
        List<LevelStats> levels = new ArrayList<>();
        for (StatValues v : StatLayers.levels(file.getConfigurationSection("levels"), base, problems, where)) {
            levels.add(LevelStats.of(v));
        }
        if (levels.isEmpty()) {
            problems.add(where + ": no levels.1, using the weapon's numbers for level 1");
            levels.add(LevelStats.of(base));
        }
        return levels;
    }

    /** The name from the file, or "" (then the language files name it) when it is missing or blank. */
    static String blankIfUnset(String name) {
        return name == null || name.isBlank() ? "" : name;
    }
}
