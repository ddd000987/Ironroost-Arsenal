package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Turns the files in {@code weapons/} into {@link WeaponDef}s, reporting every problem with file, key, value and fix. */
public final class WeaponLoader {

    /** Ids of weapons and unit types: stable lowercase codes. */
    public static final Pattern ID = Pattern.compile("[a-z0-9_\\-]{1,32}");

    private final Function<String, WeaponBehavior> behaviors;
    private final List<String> behaviorIds;

    public WeaponLoader(Function<String, WeaponBehavior> behaviors, List<String> behaviorIds) {
        this.behaviors = behaviors;
        this.behaviorIds = List.copyOf(behaviorIds);
    }

    public WeaponLoader(WeaponRegistry registry) {
        this(registry::behavior, new ArrayList<>(registry.behaviorIds()));
    }

    /**
     * Reads every file (name → contents). A file that can't be used is skipped with an error; a weapon that
     * is switched off ({@code enabled: false}) is skipped quietly.
     */
    public Map<String, WeaponDef> load(Map<String, YamlConfiguration> files, List<String> problems) {
        Map<String, WeaponDef> out = new LinkedHashMap<>();
        for (Map.Entry<String, YamlConfiguration> e : files.entrySet()) {
            String file = "weapons/" + e.getKey();
            YamlConfiguration y = e.getValue();
            if (!y.getBoolean("enabled", true)) {
                continue;
            }
            WeaponDef w = read(y, file, problems);
            if (w == null) {
                continue;
            }
            if (out.containsKey(w.id())) {
                ConfigProblems.error(problems, ConfigProblems.format(file, "id", w.id(),
                        "is already used by " + out.get(w.id()).file() + "; give one of them another id. This file is skipped"));
                continue;
            }
            out.put(w.id(), w);
        }
        return out;
    }

    WeaponDef read(YamlConfiguration y, String file, List<String> problems) {
        String id = y.getString("id", "").trim().toLowerCase(Locale.ROOT);
        if (!ID.matcher(id).matches()) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "id", id,
                    "may only use lowercase letters, digits, _ and - (1 to 32 characters); this file is skipped"));
            return null;
        }
        String behaviorId = y.getString("behavior", "").trim().toLowerCase(Locale.ROOT);
        if (behaviorId.isEmpty()) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "behavior", null,
                    "is missing; add one of: " + String.join(", ", behaviorIds) + ". This file is skipped"));
            return null;
        }
        if (behaviors.apply(behaviorId) == null) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "behavior", behaviorId,
                    "is not a behavior; use one of: " + String.join(", ", behaviorIds) + ". This file is skipped"));
            return null;
        }
        if (y.contains("levels", true)) {
            problems.add(ConfigProblems.format(file, "levels", null,
                    "is ignored: a weapon has no levels. Put level values in the turret or drone file that uses this weapon"));
        }
        // check the weapon's own numbers once here, so each type using it doesn't report them again
        StatLayers.apply(y, StatValues.BUILT_IN, false, problems, file);
        return new WeaponDef(id, behaviorId, file, y);
    }
}
