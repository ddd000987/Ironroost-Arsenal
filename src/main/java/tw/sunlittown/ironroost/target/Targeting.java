package tw.sunlittown.ironroost.target;

import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * How units pick targets. Read from config.yml {@code targeting}; each turret or drone type may override any
 * key in its own {@code targeting} section.
 *
 * <p>{@code keepTarget}: keep shooting the same target while it stays allowed and in sight, instead of picking the
 * best one again for every shot. {@code excludedRegions}: WorldGuard region ids, per target group, where that group
 * is never shot ({@code __global__} means everywhere); only used when WorldGuard is installed.
 * {@code airborneOnly}: only what is in the air is shot ({@link Airborne}).
 * {@code splitTargets}: turrets of one owner shoot different targets while there are enough (drones don't use it).
 */
public record Targeting(
        boolean lineOfSight,
        boolean ignoreInvisible,
        boolean ignoreVanished,
        boolean ignoreCreative,
        boolean ignoreSpectator,
        boolean neverTargetOwner,
        boolean ignoreOwnerPets,
        boolean bypassPermission,
        boolean ignoreNamedMobs,
        Set<String> excludedEntityTypes,
        Map<String, TargetCategory> categoryOverrides,
        boolean keepTarget,
        Map<TargetCategory, Set<String>> excludedRegions,
        boolean airborneOnly,
        boolean splitTargets) {

    public Targeting {
        excludedEntityTypes = Set.copyOf(excludedEntityTypes);
        categoryOverrides = Map.copyOf(categoryOverrides);
        excludedRegions = Map.copyOf(excludedRegions);
    }

    /** With turrets sharing out their targets. */
    public Targeting(boolean lineOfSight, boolean ignoreInvisible, boolean ignoreVanished, boolean ignoreCreative,
                     boolean ignoreSpectator, boolean neverTargetOwner, boolean ignoreOwnerPets, boolean bypassPermission,
                     boolean ignoreNamedMobs, Set<String> excludedEntityTypes, Map<String, TargetCategory> categoryOverrides,
                     boolean keepTarget, Map<TargetCategory, Set<String>> excludedRegions, boolean airborneOnly) {
        this(lineOfSight, ignoreInvisible, ignoreVanished, ignoreCreative, ignoreSpectator, neverTargetOwner,
                ignoreOwnerPets, bypassPermission, ignoreNamedMobs, excludedEntityTypes, categoryOverrides, keepTarget,
                excludedRegions, airborneOnly, true);
    }

    /** The rules as they were before keep-target and excluded regions (both off). */
    public Targeting(boolean lineOfSight, boolean ignoreInvisible, boolean ignoreVanished, boolean ignoreCreative,
                     boolean ignoreSpectator, boolean neverTargetOwner, boolean ignoreOwnerPets, boolean bypassPermission,
                     boolean ignoreNamedMobs, Set<String> excludedEntityTypes, Map<String, TargetCategory> categoryOverrides) {
        this(lineOfSight, ignoreInvisible, ignoreVanished, ignoreCreative, ignoreSpectator, neverTargetOwner,
                ignoreOwnerPets, bypassPermission, ignoreNamedMobs, excludedEntityTypes, categoryOverrides, false, Map.of(), false);
    }

    /** WorldGuard region ids where this group is never shot (lower case). */
    public Set<String> excludedRegions(TargetCategory category) {
        return excludedRegions.getOrDefault(category, Set.of());
    }

    public static final Targeting DEFAULTS = new Targeting(true, true, true, true, true, true, true, true, false,
            Set.of("ARMOR_STAND"), Map.of());

    public static Targeting read(ConfigurationSection s, Targeting base, List<String> problems, String where) {
        if (s == null) {
            return base;
        }
        Set<String> excluded = base.excludedEntityTypes;
        if (s.isList("excluded-entity-types")) {
            excluded = new HashSet<>();
            for (String name : s.getStringList("excluded-entity-types")) {
                excluded.add(name.trim().toUpperCase(Locale.ROOT));
            }
        }
        Map<String, TargetCategory> overrides = base.categoryOverrides;
        ConfigurationSection o = s.getConfigurationSection("category-overrides");
        if (o != null) {
            overrides = new HashMap<>(base.categoryOverrides);
            for (String key : o.getKeys(false)) {
                TargetCategory c = TargetCategory.parse(o.getString(key));
                if (c == null) {
                    problems.add(where + " targeting.category-overrides." + key + ": '" + o.getString(key)
                            + "' is not players/monsters/animals/others");
                } else {
                    overrides.put(key.trim().toUpperCase(Locale.ROOT), c);
                }
            }
        }
        Map<TargetCategory, Set<String>> regions = base.excludedRegions;
        ConfigurationSection r = s.getConfigurationSection("excluded-regions");
        if (r != null) {
            regions = new HashMap<>(base.excludedRegions);
            for (String key : r.getKeys(false)) {
                TargetCategory c = TargetCategory.parse(key);
                if (c == null) {
                    problems.add(where + " targeting.excluded-regions." + key + ": not players/monsters/animals/others");
                    continue;
                }
                Set<String> ids = new HashSet<>();
                for (String id : r.getStringList(key)) {
                    if (!id.isBlank()) {
                        ids.add(id.trim().toLowerCase(Locale.ROOT));
                    }
                }
                regions.put(c, Set.copyOf(ids));
            }
        }
        return new Targeting(
                s.getBoolean("line-of-sight", base.lineOfSight),
                s.getBoolean("ignore-invisible", base.ignoreInvisible),
                s.getBoolean("ignore-vanished", base.ignoreVanished),
                s.getBoolean("ignore-creative", base.ignoreCreative),
                s.getBoolean("ignore-spectator", base.ignoreSpectator),
                s.getBoolean("never-target-owner", base.neverTargetOwner),
                s.getBoolean("ignore-owner-pets", base.ignoreOwnerPets),
                s.getBoolean("bypass-permission", base.bypassPermission),
                s.getBoolean("ignore-named-mobs", base.ignoreNamedMobs),
                Set.copyOf(excluded),
                Map.copyOf(overrides),
                s.getBoolean("keep-target", base.keepTarget),
                regions,
                s.getBoolean("airborne-only", base.airborneOnly),
                s.getBoolean("split-targets", base.splitTargets));
    }
}
