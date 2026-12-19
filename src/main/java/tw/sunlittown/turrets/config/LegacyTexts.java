package tw.sunlittown.turrets.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The names and descriptions that older versions wrote into the server's own type files and config.yml
 * (see {@code legacy/old-default-texts.yml}). A file that still has exactly one of them counts as not
 * having set it, so the text comes from the language files and follows each player's language.
 */
public final class LegacyTexts {

    private static final YamlConfiguration OLD = load();

    private LegacyTexts() {
    }

    private static YamlConfiguration load() {
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = LegacyTexts.class.getResourceAsStream("/legacy/old-default-texts.yml")) {
            if (in != null) {
                y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException | InvalidConfigurationException e) {
            // nothing to compare with: every text counts as the owner's own
        }
        return y;
    }

    /** The name, or "" if it is empty or one an older version wrote. {@code group} is turret-types or ammo-items. */
    public static String name(String group, String id, String name) {
        if (name == null || name.isBlank() || name.equals(OLD.getString(group + "." + id + ".name"))) {
            return "";
        }
        return name;
    }

    /** The lore, or null if it wasn't set or is one an older version wrote. */
    public static List<String> lore(String group, String id, List<String> lore) {
        if (lore == null) {
            return null;
        }
        String key = group + "." + id + ".lore";
        if (OLD.isList(key) && OLD.getStringList(key).equals(lore)) {
            return null;
        }
        return List.copyOf(lore);
    }
}
