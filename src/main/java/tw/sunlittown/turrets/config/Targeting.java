package tw.sunlittown.turrets.config;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.turrets.model.TargetCategory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * How turrets pick targets. Read from config.yml {@code targeting}; each turret type may override any
 * key in its own {@code targeting} section.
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
        Map<String, TargetCategory> categoryOverrides) {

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
                Map.copyOf(overrides));
    }
}
