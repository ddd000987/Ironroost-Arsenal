package tw.sunlittown.turrets.type;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.UnitTypes;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One kind of turret, read from a file in {@code turrets/}. It names a weapon from {@code weapons/} and may
 * override any of the weapon's values. Server owners make a new kind by copying a file and changing its
 * {@code id}.
 */
public record TurretType(
        String id,
        /** The name from the type file, or "" to use the language files ({@code turret-types.<id>.name}). */
        String displayName,
        /** The description from the type file, or null to use the language files. */
        List<String> lore,
        String block,
        String itemModel,
        /** The behavior of its weapon ({@code hitscan}, {@code siege} …), which decides how it fires. */
        String attack,
        /** The weapon from {@code weapons/} it uses. */
        WeaponDef weapon,
        String permission,
        TargetSettings defaults,
        Set<String> playerCanChange,
        List<Priority> allowedPriorities,
        double muzzleHeight,
        Targeting targeting,
        List<LevelStats> levels,
        Effects effects,
        String damageType,
        /**
         * The weapon's file with the turret file laid over it (see {@link UnitTypes#merged}), so features read
         * their own sections ({@code ammo}, {@code siege} …) whichever file sets them.
         */
        ConfigurationSection section) {

    /** Option keys a player may be allowed to change: enabled, priority and the four target groups. */
    public static final List<String> OPTION_KEYS = List.of("enabled", "players", "monsters", "animals", "others", "priority");

    public record Effects(String particle, double particleSpacing, String shootSound, float shootVolume,
                          float shootPitch, String hitSound, float hitVolume, float hitPitch) {

        /** A weapon's or unit's {@code effects} section (null = every default). Turrets and drones read it the same way. */
        public static Effects read(org.bukkit.configuration.ConfigurationSection ef) {
            if (ef == null) {
                ef = new org.bukkit.configuration.file.YamlConfiguration();
            }
            return new Effects(
                    ef.getString("particle", "CRIT"),
                    Math.max(0.1, ef.getDouble("particle-spacing", 0.4)),
                    ef.getString("shoot-sound", "minecraft:entity.arrow.shoot"),
                    (float) ef.getDouble("shoot-volume", 0.8),
                    (float) ef.getDouble("shoot-pitch", 1.4),
                    ef.getString("hit-sound", "minecraft:entity.arrow.hit"),
                    (float) ef.getDouble("hit-volume", 0.6),
                    (float) ef.getDouble("hit-pitch", 1.2));
        }
    }

    /** The stats of a level, using the highest defined level if asked for one above it. */
    public LevelStats stats(int level) {
        int index = Math.max(1, Math.min(level, levels.size())) - 1;
        return levels.get(index);
    }

    public int maxLevel() {
        return levels.size();
    }

    public boolean canChange(String option) {
        return playerCanChange.contains(option);
    }

    public boolean canChange(TargetCategory category) {
        return playerCanChange.contains(category.key());
    }

    public Map<String, Object> describe() {
        return Map.of("id", id, "weapon", weapon.id(), "attack", attack, "levels", levels.size());
    }

    /** This type as the shared code sees it (turrets have one group, {@code default}). */
    public UnitTypeDef unitType() {
        return new UnitTypeDef(UnitKind.TURRET, id, "turrets/" + id, weapon,
                Map.of(ResolvedStats.DEFAULT_GROUP, levels.stream().map(LevelStats::values).toList()),
                section == null ? new org.bukkit.configuration.MemoryConfiguration() : section);
    }
}
