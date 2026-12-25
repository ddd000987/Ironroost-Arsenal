package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.core.UnitKind;

import java.util.List;
import java.util.Map;

/**
 * One unit type as the shared code sees it, whatever kind it is: its weapon and the numbers of each group and
 * level. Turret types also have a richer view ({@code tw.sunlittown.turrets.type.TurretType}); drone types
 * have {@code tw.sunlittown.ironroost.drone.DroneType}.
 *
 * @param groups   group id → levels (index 0 is level 1). Always has {@link ResolvedStats#DEFAULT_GROUP}.
 * @param settings the weapon's file with the unit file laid over it ({@link UnitTypes#merged}); features read their
 *                 own sections ({@code ammo} …) from it. Read-only by convention.
 * @param upgrades group id → what can be upgraded one by one (drones only; empty for turrets). The levels in
 *                 {@code groups} are then those of a drone with everything at that level.
 */
public record UnitTypeDef(UnitKind kind, String id, String file, WeaponDef weapon, Map<String, List<StatValues>> groups,
                          ConfigurationSection settings, Map<String, Upgrades> upgrades) {

    public UnitTypeDef {
        groups = Map.copyOf(groups);
        upgrades = Map.copyOf(upgrades);
        if (!groups.containsKey(ResolvedStats.DEFAULT_GROUP)) {
            throw new IllegalArgumentException(file + " has no default group");
        }
    }

    public UnitTypeDef(UnitKind kind, String id, String file, WeaponDef weapon, Map<String, List<StatValues>> groups,
                       ConfigurationSection settings) {
        this(kind, id, file, weapon, groups, settings, Map.of());
    }

    /** What a player of this group can upgrade (a group the type doesn't have uses its default group). */
    public Upgrades upgrades(String group) {
        return upgrades.getOrDefault(groups.containsKey(group == null ? "" : group) ? group : ResolvedStats.DEFAULT_GROUP,
                upgrades.get(ResolvedStats.DEFAULT_GROUP));
    }

    public int maxLevel(String group) {
        List<StatValues> levels = groups.getOrDefault(group, groups.get(ResolvedStats.DEFAULT_GROUP));
        return levels.size();
    }
}
