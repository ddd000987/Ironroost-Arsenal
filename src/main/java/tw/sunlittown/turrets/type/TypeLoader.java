package tw.sunlittown.turrets.type;

import tw.sunlittown.turrets.config.LegacyTexts;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.turrets.config.Targeting;
import tw.sunlittown.turrets.model.Priority;
import tw.sunlittown.turrets.model.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Turns the files in {@code types/} into {@link TurretType}s, listing every problem it finds. */
public final class TypeLoader {

    private static final Pattern ID = Pattern.compile("[a-z0-9_\\-]{1,32}");

    private final Predicate<String> blockExists;
    private final Predicate<String> attackExists;

    public TypeLoader(Predicate<String> blockExists, Predicate<String> attackExists) {
        this.blockExists = blockExists;
        this.attackExists = attackExists;
    }

    public Map<String, TurretType> load(Map<String, YamlConfiguration> files, Targeting globalTargeting,
                                        List<String> problems) {
        Map<String, TurretType> out = new LinkedHashMap<>();
        Set<String> blocksUsed = new LinkedHashSet<>();
        for (Map.Entry<String, YamlConfiguration> e : files.entrySet()) {
            String where = "types/" + e.getKey();
            YamlConfiguration y = e.getValue();
            if (!y.getBoolean("enabled", true)) {
                continue;
            }
            TurretType t = read(y, globalTargeting, problems, where);
            if (t == null) {
                continue;
            }
            if (out.containsKey(t.id())) {
                problems.add(where + ": id '" + t.id() + "' is used by another file too; this file is skipped");
                continue;
            }
            if (!blocksUsed.add(t.block())) {
                problems.add(where + ": block " + t.block() + " is used by another turret type too; both work, but the block can't tell them apart, so consider changing one");
            }
            out.put(t.id(), t);
        }
        return out;
    }

    TurretType read(YamlConfiguration y, Targeting globalTargeting, List<String> problems, String where) {
        String id = y.getString("id", "").trim().toLowerCase(Locale.ROOT);
        if (!ID.matcher(id).matches()) {
            problems.add(where + ": id '" + id + "' may only use lowercase letters, digits, _ and - (1 to 32 characters); this file is skipped");
            return null;
        }
        String block = y.getString("block", "LODESTONE").trim().toUpperCase(Locale.ROOT);
        if (!blockExists.test(block)) {
            problems.add(where + ": block '" + block + "' is not a placeable block; this file is skipped");
            return null;
        }
        String attack = y.getString("attack", "burst").trim().toLowerCase(Locale.ROOT);
        if (!attackExists.test(attack)) {
            problems.add(where + ": attack '" + attack + "' is not supported; this file is skipped");
            return null;
        }

        ConfigurationSection d = y.getConfigurationSection("defaults");
        if (d == null) {
            d = y.createSection("defaults");
        }
        Map<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
        ConfigurationSection dt = d.getConfigurationSection("targets");
        for (TargetCategory c : TargetCategory.values()) {
            targets.put(c, dt != null ? dt.getBoolean(c.key(), c == TargetCategory.MONSTERS) : c == TargetCategory.MONSTERS);
        }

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
        Priority defaultPriority = Priority.parse(d.getString("priority"), allowed.getFirst());
        if (!allowed.contains(defaultPriority)) {
            problems.add(where + ".defaults.priority: " + defaultPriority + " is not in allowed-priorities, using " + allowed.getFirst());
            defaultPriority = allowed.getFirst();
        }
        TargetSettings defaults = new TargetSettings(d.getBoolean("enabled", true), targets, defaultPriority);

        Set<String> canChange = new LinkedHashSet<>();
        ConfigurationSection pc = y.getConfigurationSection("player-can-change");
        for (String key : TurretType.OPTION_KEYS) {
            if (pc == null || pc.getBoolean(key, true)) {
                canChange.add(key);
            }
        }

        List<LevelStats> levels = new ArrayList<>();
        ConfigurationSection ls = y.getConfigurationSection("levels");
        if (ls != null) {
            LevelStats base = LevelStats.FALLBACK;
            for (int level = 1; ls.isConfigurationSection(String.valueOf(level)); level++) {
                base = LevelStats.read(ls.getConfigurationSection(String.valueOf(level)), base, problems,
                        where + ".levels." + level);
                levels.add(base);
            }
            for (String key : ls.getKeys(false)) {
                if (!key.matches("\\d+") || Integer.parseInt(key) > levels.size() || Integer.parseInt(key) < 1) {
                    problems.add(where + ".levels." + key + ": levels must be numbered from 1 without gaps; this level was not read");
                }
            }
        }
        if (levels.isEmpty()) {
            problems.add(where + ": no levels.1, using built-in stats");
            levels.add(LevelStats.FALLBACK);
        }

        ConfigurationSection ef = y.getConfigurationSection("effects");
        if (ef == null) {
            ef = y.createSection("effects");
        }
        TurretType.Effects effects = new TurretType.Effects(
                ef.getString("particle", "CRIT"),
                Math.max(0.1, ef.getDouble("particle-spacing", 0.4)),
                ef.getString("shoot-sound", "minecraft:entity.arrow.shoot"),
                (float) ef.getDouble("shoot-volume", 0.8),
                (float) ef.getDouble("shoot-pitch", 1.4),
                ef.getString("hit-sound", "minecraft:entity.arrow.hit"),
                (float) ef.getDouble("hit-volume", 0.6),
                (float) ef.getDouble("hit-pitch", 1.2));

        String permission = y.getString("permission", "");
        if (permission == null || permission.isBlank()) {
            permission = "ironroost.turret.place." + id;
        }
        String itemModel = y.getString("item-model", "");
        double muzzle = y.getDouble("muzzle-height", 1.2);
        if (muzzle < 1.05 || muzzle > 3) {
            problems.add(where + ".muzzle-height: " + muzzle + " must be between 1.05 and 3 (from the bottom of the block, above the turret block itself)");
            muzzle = Math.max(1.05, Math.min(3, muzzle));
        }

        return new TurretType(
                id,
                LegacyTexts.name("turret-types", id, y.getString("display-name", "")),
                LegacyTexts.lore("turret-types", id, y.isList("lore") ? y.getStringList("lore") : null),
                block,
                itemModel == null || itemModel.isBlank() ? null : itemModel.trim(),
                attack,
                permission.trim(),
                defaults,
                Set.copyOf(canChange),
                List.copyOf(allowed),
                muzzle,
                Targeting.read(y.getConfigurationSection("targeting"), globalTargeting, problems, where),
                List.copyOf(levels),
                effects,
                y.getString("damage-type", "minecraft:arrow"),
                y);
    }
}
