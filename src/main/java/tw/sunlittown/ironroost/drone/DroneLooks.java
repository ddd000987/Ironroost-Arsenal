package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.turrets.config.Lang;

import java.util.Locale;
import java.util.Set;

/**
 * How a drone's body looks: its head, its name and its model in the resource pack.
 */
final class DroneLooks {

    /** Bundled drone types that carry {@code ironroost:drone/<id>} custom model data on {@code PLAYER_HEAD} helmets. */
    static final Set<String> BUNDLED_DRONE_MODELS = Set.of(
            "faf_missile", "healing", "laser", "machine_gun", "mortar", "rivet", "shield_generator");

    private final DronesCore core;

    DroneLooks(DronesCore core) {
        this.core = core;
    }

    DroneBodies.Look look(DroneType type, Player owner, PlayerDrones s, Drone d) {
        DroneType.Look l = type.look(s.group(), d.level());
        Component name = l.name().isBlank() ? null : Lang.parse(l.name(), "type", core.typeName(type), "player",
                owner.getName(), "level", d.level());
        String customModelData = resolveCustomModelData(type, s.group(), d.level(), l);
        return new DroneBodies.Look(l.headTexture(), l.headMaterial(), name, customModelData);
    }

    static String resolveCustomModelData(DroneType type, String group, int level, DroneType.Look look) {
        if (type == null || look == null) {
            return "";
        }
        String explicit = explicitCustomModelData(type, group, level);
        if (explicit != null) {
            return explicit;
        }
        boolean isPlayerHead = (look.headTexture() != null && !look.headTexture().isBlank())
                || look.headMaterial() == null || look.headMaterial().isBlank()
                || "PLAYER_HEAD".equalsIgnoreCase(look.headMaterial().trim());
        if (!isPlayerHead) {
            return "";
        }
        String id = type.id() == null ? "" : type.id().toLowerCase(Locale.ROOT);
        return BUNDLED_DRONE_MODELS.contains(id) ? "ironroost:drone/" + id : "";
    }

    /** True for the model of a bundled type, which has one for the broken drone, too. */
    static boolean isBundledModel(String customModelData) {
        return customModelData.startsWith("ironroost:drone/")
                && BUNDLED_DRONE_MODELS.contains(customModelData.substring("ironroost:drone/".length()));
    }

    private static String explicitCustomModelData(DroneType type, String group, int level) {
        ConfigurationSection settings = type.def().settings();
        if (settings == null) {
            return null;
        }
        String value = null;
        ConfigurationSection base = settings.getConfigurationSection("appearance");
        if (base != null && base.contains("custom-model-data")) {
            value = base.getString("custom-model-data", "");
        }
        String g = group == null ? ResolvedStats.DEFAULT_GROUP : group;
        if (type.def().upgrades(g) != null && !type.def().upgrades(g).tracks().contains(UpgradeTrack.LEVEL)) {
            return value; // upgraded piece by piece: it always looks the same
        }
        ConfigurationSection lv = DronePrices.levelsSection(settings, g);
        if (lv == null && !ResolvedStats.DEFAULT_GROUP.equals(g)) {
            lv = DronePrices.levelsSection(settings, ResolvedStats.DEFAULT_GROUP);
        }
        if (lv != null) {
            for (int i = 1; i <= level; i++) {
                ConfigurationSection a = lv.getConfigurationSection(i + ".appearance");
                if (a != null && a.contains("custom-model-data")) {
                    value = a.getString("custom-model-data", "");
                }
            }
        }
        return value;
    }
}
