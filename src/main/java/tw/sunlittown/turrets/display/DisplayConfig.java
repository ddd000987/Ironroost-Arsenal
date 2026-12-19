package tw.sunlittown.turrets.display;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.turrets.platform.Holograms;

import java.util.List;
import java.util.Locale;

/** config.yml {@code display:} (the floating text above turrets). */
public record DisplayConfig(boolean enabled, ShowWhen showWhen, double distance, Who who, boolean adminsAlwaysSee,
                            int updateIntervalTicks, boolean hideWhenOff, Holograms.Style style) {

    public enum ShowWhen {
        /** Always there for everyone allowed to see it (as far as the game shows entities). */
        ALWAYS,
        /** Only for players within {@code distance} blocks. */
        NEAR,
        /** Only for players looking at the turret from within {@code distance} blocks. */
        LOOKING
    }

    public enum Who {
        EVERYONE,
        /** Only the owner. */
        OWNER,
        /** The owner and anyone who may open the turret's menu. */
        MANAGERS
    }

    public static DisplayConfig read(YamlConfiguration c, List<String> problems) {
        ConfigurationSection d = c.getConfigurationSection("display");
        if (d == null) {
            d = c.createSection("display");
        }
        ShowWhen when = parse(ShowWhen.class, d.getString("show-when", "ALWAYS"), ShowWhen.ALWAYS, "display.show-when", problems);
        Who who = parse(Who.class, d.getString("who-can-see", "EVERYONE"), Who.EVERYONE, "display.who-can-see", problems);
        double distance = d.getDouble("distance", 16);
        if (distance <= 0 || distance > 128) {
            problems.add("config.yml display.distance: " + distance + " must be between 0 and 128, using 16");
            distance = 16;
        }
        int interval = d.getInt("update-interval-ticks", 10);
        if (interval < 1 || interval > 200) {
            problems.add("config.yml display.update-interval-ticks: " + interval + " must be between 1 and 200, using 10");
            interval = 10;
        }
        String billboard = d.getString("billboard", "CENTER").trim().toUpperCase(Locale.ROOT);
        if (!List.of("FIXED", "VERTICAL", "HORIZONTAL", "CENTER").contains(billboard)) {
            problems.add("config.yml display.billboard: '" + billboard + "' is not FIXED/VERTICAL/HORIZONTAL/CENTER, using CENTER");
            billboard = "CENTER";
        }
        String bg = d.getString("background", "DEFAULT").trim();
        boolean defaultBg = bg.equalsIgnoreCase("DEFAULT");
        int argb = 0;
        if (!defaultBg && !bg.equalsIgnoreCase("NONE")) {
            String hex = bg.startsWith("#") ? bg.substring(1) : bg;
            try {
                long v = Long.parseLong(hex, 16);
                argb = hex.length() <= 6 ? (int) (0xFF000000L | v) : (int) v;
            } catch (NumberFormatException e) {
                problems.add("config.yml display.background: '" + bg + "' isn't understood; write DEFAULT, NONE or #AARRGGBB. Using DEFAULT");
                defaultBg = true;
            }
        }
        double height = d.getDouble("height", 1.6);
        if (height < 0.5 || height > 5) {
            problems.add("config.yml display.height: " + height + " must be between 0.5 and 5, using 1.6");
            height = 1.6;
        }
        double scale = d.getDouble("scale", 1.0);
        if (scale <= 0 || scale > 5) {
            problems.add("config.yml display.scale: " + scale + " must be between 0 and 5, using 1");
            scale = 1;
        }
        Holograms.Style style = new Holograms.Style(height, billboard, d.getBoolean("shadow", true),
                d.getBoolean("see-through", false), defaultBg, argb, (float) scale,
                Math.max(20, d.getInt("line-width", 200)), (float) Math.max(0.1, d.getDouble("view-range", 1.0)));
        return new DisplayConfig(d.getBoolean("enabled", true), when, distance, who,
                d.getBoolean("admins-always-see", true), interval, d.getBoolean("hide-when-off", false), style);
    }

    private static <E extends Enum<E>> E parse(Class<E> kind, String raw, E fallback, String key, List<String> problems) {
        try {
            return Enum.valueOf(kind, String.valueOf(raw).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("config.yml " + key + ": '" + raw + "' isn't understood, using " + fallback);
            return fallback;
        }
    }
}
