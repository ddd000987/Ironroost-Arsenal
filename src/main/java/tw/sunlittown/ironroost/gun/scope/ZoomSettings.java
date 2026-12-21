package tw.sunlittown.ironroost.gun.scope;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;

/**
 * config.yml {@code guns.zoom} (plan 6.4).
 *
 * @param method how scopes zoom
 * @param nightVision false switches the night vision of every scope off
 */
public record ZoomSettings(ZoomMethod method, boolean nightVision) {

    public static final ZoomSettings DEFAULTS = new ZoomSettings(ZoomMethod.AUTO, true);

    public static ZoomSettings read(ConfigurationSection s, List<String> problems) {
        if (s == null) {
            return DEFAULTS;
        }
        String text = s.getString("method", "auto");
        ZoomMethod m = ZoomMethod.parse(text);
        if (m == null) {
            problems.add(ConfigProblems.format("config.yml", "guns.zoom.method", text,
                    "must be auto, attribute, walkspeed or packetevents; using auto"));
            m = ZoomMethod.AUTO;
        }
        Object nv = s.get("night-vision");
        boolean night = true;
        if (nv instanceof Boolean b) {
            night = b;
        } else if (nv != null) {
            problems.add(ConfigProblems.format("config.yml", "guns.zoom.night-vision", nv, "must be true or false; using true"));
        }
        return new ZoomSettings(m, night);
    }
}
