package tw.sunlittown.turrets.money;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.turrets.config.Merge;

import java.util.List;

/** config.yml {@code repair:} (a type file's own {@code repair:} can change any of it for that type). */
public record RepairRules(boolean enabled, Who who, double moneyPerHealth, double minimumPrice, boolean allowPartial,
                          double waitAfterDamageSeconds, String sound, float volume, float pitch, boolean announceToOwner) {

    /** Who may pay to repair a turret (admins always may). */
    public enum Who { OWNER, MANAGERS }

    public static RepairRules read(ConfigurationSection s, List<String> problems, String where) {
        return new RepairRules(
                s.getBoolean("enabled", false),
                Merge.choice(s, "who-can-repair", Who.MANAGERS, problems, where),
                Merge.clamp(s, "money-per-health", 10, 0, 1_000_000_000, problems, where),
                Merge.clamp(s, "minimum-price", 0, 0, 1_000_000_000, problems, where),
                s.getBoolean("allow-partial", true),
                Merge.clamp(s, "wait-after-damage-seconds", 10, 0, 86_400, problems, where),
                s.getString("sound", "minecraft:block.anvil.use"),
                (float) Merge.clamp(s, "volume", 1.0, 0, 10, problems, where),
                (float) Merge.clamp(s, "pitch", 1.0, 0.5, 2, problems, where),
                s.getBoolean("announce-to-owner", true));
    }
}
