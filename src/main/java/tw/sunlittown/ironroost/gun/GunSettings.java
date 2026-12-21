package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;

/**
 * config.yml {@code guns:} (plan 6.2). G01 reads what the skeleton uses; the whole section stays in {@link #section}
 * for the phases that read the rest (friendly fire, block damage and the projectile limit from G02/G05, zoom from G04,
 * the resource pack from G04R). Every key is in the bundled config.yml from G01 on, so servers get them all at once.
 *
 * @param enabled false switches every gun off: their keys do their vanilla thing and none can be given
 * @param writeBackIdleTicks ticks after the last shot before the magazine is written to the item (plan 6.5, used from G03)
 * @param modelMode how gun items point at their model (plan 6.6)
 */
public record GunSettings(boolean enabled, int writeBackIdleTicks, ModelMode modelMode, ConfigurationSection section) {

    public static final GunSettings DEFAULTS = new GunSettings(true, 20, ModelMode.CUSTOM_MODEL_DATA, new YamlConfiguration());

    public static GunSettings read(ConfigurationSection s, List<String> problems) {
        if (s == null) {
            return DEFAULTS;
        }
        boolean enabled = s.getBoolean("enabled", true);
        int idle = s.getInt("write-back-idle-ticks", 20);
        if (idle < 1 || idle > 20 * 60) {
            problems.add(ConfigProblems.format("config.yml", "guns.write-back-idle-ticks", s.get("write-back-idle-ticks"),
                    "must be from 1 to 1200 ticks; using 20"));
            idle = 20;
        }
        String modeText = s.getString("resource-pack.model-mode", ModelMode.CUSTOM_MODEL_DATA.key());
        ModelMode mode = ModelMode.parse(modeText);
        if (mode == null) {
            problems.add(ConfigProblems.format("config.yml", "guns.resource-pack.model-mode", modeText,
                    "must be custom-model-data or item-model; using custom-model-data"));
            mode = ModelMode.CUSTOM_MODEL_DATA;
        }
        return new GunSettings(enabled, idle, mode, s);
    }
}
