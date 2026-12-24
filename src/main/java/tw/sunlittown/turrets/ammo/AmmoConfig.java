package tw.sunlittown.turrets.ammo;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;

/** config.yml {@code ammo:}: how ammo behaves on this server. The ammo kinds themselves are in ammo.yml. */
public record AmmoConfig(
        boolean enabled,
        long defaultCapacity,
        boolean infinitePermission,
        boolean rememberOfflinePermission,
        boolean notifyOwnerWhenEmpty,
        int notifyCooldownSeconds,
        boolean returnOnPickUp,
        boolean returnOnBreak,
        boolean dropOnDestroy,
        boolean clickInventoryToDeposit,
        boolean trustedCanDeposit,
        boolean takeOut,
        boolean trustedCanWithdraw,
        boolean startingAmmoOnlyNewItems) {

    /** Most rounds a unit may hold. */
    public static final long MAX_CAPACITY = 1_000_000_000L;

    public static AmmoConfig read(YamlConfiguration c, List<String> problems) {
        ConfigurationSection a = c.getConfigurationSection("ammo");
        if (a == null) {
            a = c.createSection("ammo");
        }
        long capacity = a.getLong("default-capacity", 576);
        if (capacity < 1 || capacity > MAX_CAPACITY) {
            problems.add(ConfigProblems.format("config.yml", "ammo.default-capacity", capacity,
                    "must be from 1 to " + MAX_CAPACITY + "; using 576"));
            capacity = 576;
        }
        if (a.isConfigurationSection("items")) {
            problems.add(ConfigProblems.format("config.yml", "ammo.items", null,
                    "the ammo kinds are now in ammo.yml; this list is not read any more (move your kinds to ammo.yml and"
                            + " delete it here)"));
        }
        int cooldown = a.getInt("notify-cooldown-seconds", 300);
        return new AmmoConfig(
                a.getBoolean("enabled", true),
                capacity,
                a.getBoolean("infinite-permission", true),
                a.getBoolean("remember-offline-permission", true),
                a.getBoolean("notify-owner-when-empty", true),
                Math.max(0, cooldown),
                a.getBoolean("return-on-pick-up", true),
                a.getBoolean("return-on-break", true),
                a.getBoolean("drop-on-destroy", true),
                a.getBoolean("click-inventory-to-deposit", true),
                a.getBoolean("trusted-can-deposit", true),
                a.getBoolean("take-out", false),
                a.getBoolean("trusted-can-withdraw", false),
                a.getBoolean("starting-ammo-only-new-items", true));
    }
}
