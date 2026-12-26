package tw.sunlittown.turrets.config;

import tw.sunlittown.ironroost.target.Targeting;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;
import java.util.Locale;

/** Everything in config.yml, read once per start or reload. */
public record Settings(
        int scanIntervalTicks,
        int maxSightChecksPerScan,
        int autosaveSeconds,
        BreakMode breakMode,
        boolean adminsCanBreak,
        boolean dropItemOnBreak,
        boolean explosionProof,
        boolean fireProof,
        boolean mobGriefProof,
        boolean removeWhenBlockMissing,
        boolean openMenuOnRightClick,
        boolean sneakWithBlockPlacesNormally,
        boolean adminsOpenAnyMenu,
        boolean giveItemOnMenuRemove,
        boolean dropIfInventoryFull,
        boolean confirmMenuRemove,
        boolean trustedCanRemove,
        boolean adminRemoveClearsBlock,
        int listPageSize,
        int giveMaxAmount,
        int giveMaxGuns,
        int giveMaxAmmo,
        boolean debug,
        boolean keepLevelOnPickUp,
        Targeting targeting,
        int idleScanIntervalTicks) {

    public enum BreakMode {
        /** Only the menu's remove button removes a turret. */
        MENU_ONLY,
        /** The owner may also break the block. */
        OWNER,
        /** Anyone allowed to break blocks there may break it. */
        ANYONE;

        static BreakMode parse(String s, List<String> problems) {
            try {
                return valueOf(String.valueOf(s).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                problems.add("config.yml protection.break-mode: '" + s + "' is not MENU_ONLY/OWNER/ANYONE, using OWNER");
                return OWNER;
            }
        }
    }

    public static Settings read(YamlConfiguration c, List<String> problems) {
        ConfigurationSection p = section(c, "protection");
        ConfigurationSection i = section(c, "interaction");
        ConfigurationSection r = section(c, "removal");
        ConfigurationSection cmd = section(c, "commands");
        return new Settings(
                clamp(c.getInt("scan-interval-ticks", 5), 1, 200, "scan-interval-ticks", problems),
                clamp(c.getInt("max-sight-checks-per-scan", 24), 1, 1000, "max-sight-checks-per-scan", problems),
                clamp(c.getInt("autosave-seconds", 30), 5, 3600, "autosave-seconds", problems),
                BreakMode.parse(p.getString("break-mode", "OWNER"), problems),
                p.getBoolean("admins-can-break", true),
                p.getBoolean("drop-item-on-break", true),
                p.getBoolean("explosion-proof", true),
                p.getBoolean("fire-proof", true),
                p.getBoolean("mob-grief-proof", true),
                p.getBoolean("remove-when-block-missing", true),
                i.getBoolean("open-menu-on-right-click", true),
                i.getBoolean("sneak-with-block-places-normally", true),
                i.getBoolean("admins-open-any-menu", true),
                r.getBoolean("give-item-back", true),
                r.getBoolean("drop-if-inventory-full", true),
                r.getBoolean("confirm", true),
                r.getBoolean("trusted-can-remove", false),
                r.getBoolean("admin-remove-clears-block", true),
                clamp(cmd.getInt("list-page-size", 8), 1, 50, "commands.list-page-size", problems),
                clamp(cmd.getInt("give-max-amount", 64), 1, 2304, "commands.give-max-amount", problems),
                clamp(cmd.getInt("give-max-guns", 64), 1, 2304, "commands.give-max-guns", problems),
                clamp(cmd.getInt("give-max-ammo", 6400), 1, 147456, "commands.give-max-ammo", problems),
                c.getBoolean("debug", false),
                section(c, "upgrade").getBoolean("keep-level-on-pick-up", true),
                Targeting.read(c.getConfigurationSection("targeting"), Targeting.DEFAULTS, problems, "config.yml"),
                idleScan(c, problems));
    }

    /** {@code idle-scan-interval-ticks}: never below the normal scan interval. */
    private static int idleScan(YamlConfiguration c, List<String> problems) {
        int scan = Math.max(1, Math.min(200, c.getInt("scan-interval-ticks", 5)));
        int idle = clamp(c.getInt("idle-scan-interval-ticks", 10), 1, 200, "idle-scan-interval-ticks", problems);
        return Math.max(scan, idle);
    }

    private static ConfigurationSection section(YamlConfiguration c, String key) {
        ConfigurationSection s = c.getConfigurationSection(key);
        return s != null ? s : c.createSection(key);
    }

    static int clamp(int v, int min, int max, String key, List<String> problems) {
        if (v < min || v > max) {
            int fixed = Math.max(min, Math.min(max, v));
            problems.add("config.yml " + key + ": " + v + " is outside " + min + " to " + max + ", using " + fixed);
            return fixed;
        }
        return v;
    }
}
