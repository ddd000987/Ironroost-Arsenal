package tw.sunlittown.ironroost.drone;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.ironroost.weapon.Upgrades;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.money.RepairRules;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.CostKind;
import tw.sunlittown.turrets.upgrade.Payments;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a drone type costs (plan 7.2 points 5 and 6): buying it ({@code shop:}), each level of each upgrade
 * ({@code cost:} and {@code permission:} under it), the actions that may cost something ({@code costs:} park, pursue,
 * swap) and repairing it (config.yml {@code drones.repair}, with the type's own {@code repair:} over it). Prices are
 * the same kinds turrets use ({@code items}, {@code money}), read by the same {@link CostKind}s. A price with a part
 * that couldn't be read can't be paid at all (never free).
 */
public record DronePrices(boolean shopEnabled, List<Cost> shop, Map<String, Map<UpgradeTrack, List<LevelPrice>>> levels,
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

    /** The price of raising one upgrade to {@code level} (a group the type doesn't have uses its default group). */
    public LevelPrice level(String group, UpgradeTrack track, int level) {
        Map<UpgradeTrack, List<LevelPrice>> all = levels.get(group == null ? ResolvedStats.DEFAULT_GROUP : group);
        if (all == null) {
            all = levels.getOrDefault(ResolvedStats.DEFAULT_GROUP, Map.of());
        }
        List<LevelPrice> list = all.get(track);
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
        List<Cost> shop = shopSection == null ? List.of() : Payments.read(shopSection, "cost", kinds, problems,
                file + " shop.cost");

        Map<String, Map<UpgradeTrack, List<LevelPrice>>> levels = new LinkedHashMap<>();
        for (String group : type.def().groups().keySet()) {
            Upgrades up = type.def().upgrades(group);
            if (up == null) {
                continue;
            }
            Map<UpgradeTrack, List<LevelPrice>> each = new EnumMap<>(UpgradeTrack.class);
            for (UpgradeTrack track : up.tracks()) {
                List<LevelPrice> list = new ArrayList<>();
                list.add(LevelPrice.FREE);
                for (int level = 2; level <= up.max(track); level++) {
                    ConfigurationSection one = up.step(track, level);
                    String where = file + " groups." + group + (track == UpgradeTrack.LEVEL ? ".levels." : ".upgrades." + track.id() + ".")
                            + level;
                    String perm = one.getString("permission", "");
                    list.add(new LevelPrice(Payments.read(one, "cost", kinds, problems, where + ".cost"), perm == null ? "" : perm.trim()));
                }
                each.put(track, List.copyOf(list));
            }
            levels.put(group, each);
        }

        Map<String, List<Cost>> actions = new LinkedHashMap<>();
        ConfigurationSection c = s.getConfigurationSection("costs");
        if (c != null) {
            for (String key : c.getKeys(false)) {
                if (!ACTIONS.contains(key)) {
                    problems.add(file + " costs." + key + ": not an action that can cost something (park, pursue, swap); skipped");
                    continue;
                }
                List<Cost> parts = Payments.read(c, key, kinds, problems, file + " costs." + key);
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
}
