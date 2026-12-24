package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * What can be upgraded about a drone type in one group, and what each step changes:
 *
 * <pre>
 * upgrades:
 *   speed:
 *     2: {flight-speed: 9.5, cost: {money: 150}}
 *     3: {flight-speed: 11, cost: {money: 400}}
 * </pre>
 *
 * Every track is at level 1 at first and its steps are laid over the group's numbers one after another. Level 1 may be
 * left out: it is what the drone starts with.
 */
public final class Upgrades {

    private final StatValues base;
    /** By track: the section of each level (index 0 is level 1; null = nothing of its own). */
    private final Map<UpgradeTrack, List<ConfigurationSection>> steps;

    private Upgrades(StatValues base, Map<UpgradeTrack, List<ConfigurationSection>> steps) {
        this.base = base;
        this.steps = Collections.unmodifiableMap(new EnumMap<>(steps));
    }

    /** A type upgraded as a whole: {@code levels:} with this many levels in it. */
    static Upgrades whole(ConfigurationSection levels, int count, StatValues base) {
        List<ConfigurationSection> list = new ArrayList<>();
        for (int level = 1; level <= count; level++) {
            list.add(levels.getConfigurationSection(String.valueOf(level)));
        }
        return new Upgrades(base, Map.of(UpgradeTrack.LEVEL, list));
    }

    /** Reads {@code upgrades:}; whatever can't be used is reported and left out. Null if nothing is left. */
    static Upgrades read(ConfigurationSection s, StatValues base, List<String> problems, String where) {
        EnumMap<UpgradeTrack, List<ConfigurationSection>> out = new EnumMap<>(UpgradeTrack.class);
        Map<String, String> usedBy = new HashMap<>();
        for (String key : s.getKeys(false)) {
            UpgradeTrack track = UpgradeTrack.of(key);
            ConfigurationSection own = s.getConfigurationSection(key);
            if (track == null || track == UpgradeTrack.LEVEL || own == null) {
                ConfigProblems.error(problems, where + "." + key + ": not something that can be upgraded; use "
                        + String.join(", ", UpgradeTrack.ids()) + ". It was not read");
                continue;
            }
            List<ConfigurationSection> list = new ArrayList<>();
            list.add(own.getConfigurationSection("1"));
            for (int level = 2; own.isConfigurationSection(String.valueOf(level)); level++) {
                list.add(own.getConfigurationSection(String.valueOf(level)));
            }
            StatValues v = base;
            Set<String> numbers = new java.util.HashSet<>();
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) != null) {
                    v = StatLayers.apply(list.get(i), v, true, problems, where + "." + key + "." + (i + 1));
                    numbers.addAll(list.get(i).getKeys(false));
                }
            }
            for (String n : own.getKeys(false)) {
                long level = n.matches("\\d{1,9}") ? Long.parseLong(n) : -1;
                if (level < 1 || level > list.size()) {
                    problems.add(where + "." + key + "." + n + ": levels must be numbered from 1 without gaps; this level was not read");
                }
            }
            numbers.removeAll(Set.of("cost", "permission"));
            for (String n : numbers) {
                String other = usedBy.putIfAbsent(n, key);
                if (other != null) {
                    problems.add(where + "." + key + ": " + n + " is already changed by " + other
                            + "; a number should stand in one upgrade only, or one overwrites the other");
                }
            }
            out.put(track, list);
        }
        return out.isEmpty() ? null : new Upgrades(base, out);
    }

    /** What can be upgraded, in the order it is shown. */
    public Set<UpgradeTrack> tracks() {
        return steps.keySet();
    }

    /** The highest level of a track; 1 for one this type doesn't have. */
    public int max(UpgradeTrack track) {
        List<ConfigurationSection> list = steps.get(track);
        return list == null ? 1 : list.size();
    }

    /** The highest level any track has. */
    public int max() {
        return steps.values().stream().mapToInt(List::size).max().orElse(1);
    }

    /** What the file says about one level of a track (its price, for example), or null. */
    public ConfigurationSection step(UpgradeTrack track, int level) {
        List<ConfigurationSection> list = steps.get(track);
        return list == null || level < 1 || level > list.size() ? null : list.get(level - 1);
    }

    /** {@code level} as this track can have it. */
    public int clamp(UpgradeTrack track, int level) {
        return Math.max(1, Math.min(level, max(track)));
    }

    /** The numbers with every track at its level. */
    StatValues values(ToIntFunction<UpgradeTrack> levels) {
        StatValues v = base;
        for (Map.Entry<UpgradeTrack, List<ConfigurationSection>> e : steps.entrySet()) {
            int level = clamp(e.getKey(), levels.applyAsInt(e.getKey()));
            for (ConfigurationSection s : e.getValue().subList(0, level)) {
                v = s == null ? v : StatLayers.apply(s, v, true, new ArrayList<>(), "");
            }
        }
        return v;
    }

    /** One number for each combination of levels. */
    long index(ToIntFunction<UpgradeTrack> levels) {
        long out = 0;
        for (Map.Entry<UpgradeTrack, List<ConfigurationSection>> e : steps.entrySet()) {
            out = out * e.getValue().size() + clamp(e.getKey(), levels.applyAsInt(e.getKey())) - 1;
        }
        return out;
    }

    /** The level all of them have reached; a track that can't go that far doesn't count. */
    public int reached(ToIntFunction<UpgradeTrack> levels) {
        return steps.keySet().stream().filter(t -> levels.applyAsInt(t) < max(t)).mapToInt(t -> Math.max(1, levels.applyAsInt(t)))
                .min().orElse(max());
    }
}
