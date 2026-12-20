package tw.sunlittown.ironroost.drone;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.money.RepairRules;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.CostKind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a drone type costs (plan 7.2 points 5 and 6): buying it ({@code shop:}), each level ({@code cost:} and
 * {@code permission:} under a level of a group), the actions that may cost something ({@code costs:} park, pursue,
 * swap) and repairing it (config.yml {@code drones.repair}, with the type's own {@code repair:} over it). Prices are
 * the same kinds turrets use ({@code items}, {@code money}), read by the same {@link CostKind}s. A price with a part
 * that couldn't be read can't be paid at all (never free).
 */
public record DronePrices(boolean shopEnabled, List<Cost> shop, Map<String, List<LevelPrice>> levels,
                          Map<String, List<Cost>> actions, RepairRules repair) {

    /** The actions {@code costs:} may price. */
    public static final Set<String> ACTIONS = Set.of("park", "pursue", "swap");

    /** The price and permission of reaching one level (level 1 is never bought: free, no permission). */
    public record LevelPrice(List<Cost> cost, String permission) {
        public static final LevelPrice FREE = new LevelPrice(List.of(), "");
    }

    public static final DronePrices NONE = new DronePrices(false, List.of(), Map.of(), Map.of(),
            RepairRules.read(new org.bukkit.configuration.MemoryConfiguration(), new ArrayList<>(), ""));

    public DronePrices {
        shop = List.copyOf(shop);
        levels = Map.copyOf(levels);
        actions = Map.copyOf(actions);
    }

    /** The price of reaching {@code level} in a group (a group the type doesn't have uses its default group). */
    public LevelPrice level(String group, int level) {
        List<LevelPrice> list = levels.get(group);
        if (list == null) {
            list = levels.get(ResolvedStats.DEFAULT_GROUP);
        }
        if (list == null || level < 2 || level > list.size()) {
            return LevelPrice.FREE;
        }
        return list.get(level - 1);
    }

    /** The price of an action ({@code park}, {@code pursue}, {@code swap}); empty = free. */
    public List<Cost> action(String id) {
        return actions.getOrDefault(id, List.of());
    }

    /** Reads a type's prices from its merged settings (its file over its weapon's). */
    public static DronePrices read(DroneType type, Map<String, CostKind> kinds, ConfigurationSection globalRepair,
                                   List<String> problems) {
        ConfigurationSection s = type.def().settings();
        String file = type.file();
        ConfigurationSection shopSection = s.getConfigurationSection("shop");
        boolean shopEnabled = shopSection != null && shopSection.getBoolean("enabled", true);
        List<Cost> shop = shopSection == null ? List.of() : costs(shopSection.getConfigurationSection("cost"), kinds, problems,
                file + " shop.cost");

        Map<String, List<LevelPrice>> levels = new LinkedHashMap<>();
        for (String group : type.def().groups().keySet()) {
            ConfigurationSection lv = levelsSection(s, group);
            int max = type.def().groups().get(group).size();
            List<LevelPrice> list = new ArrayList<>();
            list.add(LevelPrice.FREE);
            for (int level = 2; level <= max; level++) {
                ConfigurationSection one = lv == null ? null : lv.getConfigurationSection(String.valueOf(level));
                String where = file + " " + (group.equals(ResolvedStats.DEFAULT_GROUP) && s.isConfigurationSection("levels")
                        ? "" : "groups." + group + ".") + "levels." + level;
                List<Cost> cost = one == null ? List.of() : costs(one.getConfigurationSection("cost"), kinds, problems, where + ".cost");
                String perm = one == null ? "" : one.getString("permission", "");
                list.add(new LevelPrice(cost, perm == null ? "" : perm.trim()));
            }
            levels.put(group, List.copyOf(list));
        }

        Map<String, List<Cost>> actions = new LinkedHashMap<>();
        ConfigurationSection c = s.getConfigurationSection("costs");
        if (c != null) {
            for (String key : c.getKeys(false)) {
                if (!ACTIONS.contains(key)) {
                    problems.add(file + " costs." + key + ": not an action that can cost something (park, pursue, swap); skipped");
                    continue;
                }
                List<Cost> parts = costs(c.getConfigurationSection(key), kinds, problems, file + " costs." + key);
                if (!parts.isEmpty()) {
                    actions.put(key, parts);
                }
            }
        }
        RepairRules repair = RepairRules.read(Merge.of(globalRepair, s.getConfigurationSection("repair")), problems,
                file + " repair");
        return new DronePrices(shopEnabled, shop, levels, actions, repair);
    }

    /** {@code levels} of a group: {@code groups.<g>.levels}, or a plain {@code levels} for the default group. */
    static ConfigurationSection levelsSection(ConfigurationSection s, String group) {
        ConfigurationSection g = s.getConfigurationSection("groups." + group + ".levels");
        if (g == null && group.equals(ResolvedStats.DEFAULT_GROUP)) {
            g = s.getConfigurationSection("levels");
        }
        return g;
    }

    /** The parts of one price, money last. Kinds nobody knows are reported and skipped. */
    static List<Cost> costs(ConfigurationSection cost, Map<String, CostKind> kinds, List<String> problems, String where) {
        if (cost == null) {
            return List.of();
        }
        List<Cost> parts = new ArrayList<>();
        boolean broken = false;
        for (String key : cost.getKeys(false)) {
            CostKind kind = kinds.get(key);
            if (kind == null) {
                problems.add(where + "." + key + ": this kind of price isn't supported (supported: " + String.join(", ", kinds.keySet())
                        + "); it can't be paid until it is fixed");
                broken = true;
                continue;
            }
            int before = problems.size();
            Cost c = kind.read(cost, problems, where);
            if (c != null) {
                parts.add(c);
            }
            broken |= c == null || problems.size() > before;
        }
        if (broken) {
            // a price with a part that couldn't be read is never free (or cheaper than written): it can't be paid
            parts.add(tw.sunlittown.turrets.upgrade.UnreadableCost.INSTANCE);
        }
        parts.sort(Comparator.comparingInt(Cost::order));
        return List.copyOf(parts);
    }
}
