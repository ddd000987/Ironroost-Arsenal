package tw.sunlittown.turrets.upgrade;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;
import java.util.Locale;

/** config.yml {@code upgrade:}. */
public record UpgradeConfig(boolean enabled, Who who, boolean confirm, String sound, float volume, float pitch,
                            boolean announceToOwner) {

    /** Who may upgrade a turret (admins always may). */
    public enum Who {
        OWNER,
        /** The owner and anyone who may open the turret's menu (trusted players, when allowed). */
        MANAGERS
    }

    public static UpgradeConfig read(YamlConfiguration c, List<String> problems) {
        ConfigurationSection u = c.getConfigurationSection("upgrade");
        if (u == null) {
            u = c.createSection("upgrade");
        }
        Who who;
        String raw = u.getString("who-can-upgrade", "OWNER");
        try {
            who = Who.valueOf(String.valueOf(raw).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("config.yml upgrade.who-can-upgrade: '" + raw + "' is not OWNER/MANAGERS, using OWNER");
            who = Who.OWNER;
        }
        return new UpgradeConfig(u.getBoolean("enabled", true), who, u.getBoolean("confirm", true),
                u.getString("sound", "minecraft:entity.player.levelup"),
                (float) u.getDouble("volume", 1.0), (float) u.getDouble("pitch", 1.2),
                u.getBoolean("announce-to-owner", true));
    }
}
