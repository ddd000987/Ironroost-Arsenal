package tw.sunlittown.turrets.type;

import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Keeps the bundled {@code turrets/*.yml} up to date with the plugin. Each file has its own {@code config-version}
 * (none = 1). A value that still is the old bundled one gets the new one; anything the server owner changed stays, and
 * files the owner made themselves are never touched.
 */
public final class TurretFiles {

    public static final String KEY = "config-version";
    /**
     * <ul>
     *   <li>1: the files before this key existed</li>
     *   <li>2: the bundled turrets are large (about two blocks tall): head height, head scale and muzzle height;
     *   and they are sold ({@code shop:})</li>
     * </ul>
     */
    public static final int CURRENT = 2;

    /** The look of the bundled turrets before version 2. The head's height and scale only change together. */
    private record OldLook(double scale, double muzzle) {
    }

    private static final double OLD_HEIGHT = 1.3;
    private static final Map<String, OldLook> V1 = Map.of(
            "burst.yml", new OldLook(0.5, 1.2),
            "siege.yml", new OldLook(0.5, 1.4),
            "healing.yml", new OldLook(0.45, 1.2),
            "slowness.yml", new OldLook(0.45, 1.2));

    private TurretFiles() {
    }

    /**
     * Brings one file up to date in memory. Returns true when it changed and should be saved. {@code bundled} is the
     * jar's file of the same name, or null for a file of the owner's own.
     */
    public static boolean upgrade(String fileName, YamlConfiguration y, YamlConfiguration bundled, List<String> problems) {
        OldLook old = V1.get(fileName);
        if (bundled == null || old == null) {
            return false;
        }
        Object v = y.get(KEY);
        if (v != null && !(v instanceof Integer)) {
            problems.add(ConfigProblems.format("turrets/" + fileName, KEY, v, "is not a whole number; it is set to "
                    + CURRENT + ". Leave this value as the plugin writes it"));
        }
        int from = v instanceof Integer n ? n : 1;
        if (from >= CURRENT) {
            return false;
        }
        boolean ownModel = !y.getString("head.item-model", "").isBlank() || y.contains("head.custom-model-data", true)
                || !bundled.getString("head.item", "").equalsIgnoreCase(y.getString("head.item", ""));
        if (!ownModel && is(y, "head.height", OLD_HEIGHT) && is(y, "head.scale", old.scale())) {
            take(y, bundled, "head.height");
            take(y, bundled, "head.scale");
            if (is(y, "muzzle-height", old.muzzle())) {
                take(y, bundled, "muzzle-height");
            }
        }
        if (!y.contains("shop", true) && bundled.isConfigurationSection("shop")) {
            for (String key : bundled.getConfigurationSection("shop").getKeys(true)) {
                if (!bundled.isConfigurationSection("shop." + key)) {
                    take(y, bundled, "shop." + key);
                }
            }
            y.setComments("shop", bundled.getComments("shop"));
        }
        y.set(KEY, CURRENT);
        y.setComments(KEY, bundled.getComments(KEY));
        return true;
    }

    private static boolean is(YamlConfiguration y, String key, double value) {
        return y.get(key) instanceof Number n && Math.abs(n.doubleValue() - value) < 1e-6;
    }

    private static void take(YamlConfiguration y, YamlConfiguration bundled, String key) {
        y.set(key, bundled.get(key));
        y.setComments(key, bundled.getComments(key));
    }

    /** Saves a file {@link #upgrade} changed; a failure is a problem line, never an error. */
    public static void save(Path dataFolder, String fileName, YamlConfiguration y, List<String> problems) {
        try {
            y.save(dataFolder.resolve("turrets").resolve(fileName).toFile());
        } catch (IOException e) {
            problems.add("turrets/" + fileName + " could not be saved after an update: " + e.getMessage());
        }
    }
}
