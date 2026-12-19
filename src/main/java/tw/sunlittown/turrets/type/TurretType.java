package tw.sunlittown.turrets.type;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.turrets.config.Targeting;
import tw.sunlittown.turrets.model.Priority;
import tw.sunlittown.turrets.model.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One kind of turret, read from a file in {@code types/}. Server owners make a new kind by copying a file
 * and changing its {@code id}. The whole file is kept in {@link #section()} so later features can read
 * their own keys from it.
 */
public record TurretType(
        String id,
        /** The name from the type file, or "" to use the language files ({@code turret-types.<id>.name}). */
        String displayName,
        /** The description from the type file, or null to use the language files. */
        List<String> lore,
        String block,
        String itemModel,
        String attack,
        String permission,
        TargetSettings defaults,
        Set<String> playerCanChange,
        List<Priority> allowedPriorities,
        double muzzleHeight,
        Targeting targeting,
        List<LevelStats> levels,
        Effects effects,
        String damageType,
        ConfigurationSection section) {

    /** Option keys a player may be allowed to change: enabled, priority and the four target groups. */
    public static final List<String> OPTION_KEYS = List.of("enabled", "players", "monsters", "animals", "others", "priority");

    public record Effects(String particle, double particleSpacing, String shootSound, float shootVolume,
                          float shootPitch, String hitSound, float hitVolume, float hitPitch) {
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
        return Map.of("id", id, "attack", attack, "levels", levels.size());
    }
}
