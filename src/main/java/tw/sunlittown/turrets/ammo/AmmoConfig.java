package tw.sunlittown.turrets.ammo;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** config.yml {@code ammo:}. */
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
        boolean trustedCanWithdraw,
        boolean startingAmmoOnlyNewItems,
        Map<String, AmmoItem> items) {

    static final Pattern ID = Pattern.compile("[a-z0-9_\\-]{1,32}");

    public static AmmoConfig read(YamlConfiguration c, Predicate<String> isItem, List<String> problems) {
        ConfigurationSection a = c.getConfigurationSection("ammo");
        if (a == null) {
            a = c.createSection("ammo");
        }
        long capacity = a.getLong("default-capacity", 576);
        if (capacity < 1) {
            problems.add("config.yml ammo.default-capacity: " + capacity + " must be above 0, using 576");
            capacity = 576;
        }
        Map<String, AmmoItem> items = new LinkedHashMap<>();
        ConfigurationSection is = a.getConfigurationSection("items");
        if (is != null) {
            for (String rawId : is.getKeys(false)) {
                String id = rawId.toLowerCase(Locale.ROOT);
                String where = "config.yml ammo.items." + rawId;
                ConfigurationSection s = is.getConfigurationSection(rawId);
                if (s == null) {
                    problems.add(where + ": must be a section (material, rounds...), skipped");
                    continue;
                }
                if (!ID.matcher(id).matches() || id.equals(AmmoStock.FREE)) {
                    problems.add(where + ": the code may only use lowercase letters, digits, _ and - (1 to 32 characters), skipped");
                    continue;
                }
                String material = s.getString("material", "").trim().toUpperCase(Locale.ROOT);
                if (!isItem.test(material)) {
                    problems.add(where + ".material: '" + material + "' is not an item, skipped");
                    continue;
                }
                long rounds = s.getLong("rounds", 1);
                if (rounds < 1) {
                    problems.add(where + ".rounds: " + rounds + " must be above 0, using 1");
                    rounds = 1;
                }
                String model = s.getString("item-model", "");
                items.put(id, new AmmoItem(id, material, s.getBoolean("custom", false),
                        blankIfUnset(s.getString("display-name", "")),
                        s.isList("lore") ? List.copyOf(s.getStringList("lore")) : null,
                        model == null || model.isBlank() ? null : model.trim(), s.getBoolean("glow", false), rounds));
            }
        }
        List<String> plainMaterials = new ArrayList<>();
        for (AmmoItem i : items.values()) {
            if (!i.custom()) {
                if (plainMaterials.contains(i.material())) {
                    problems.add("config.yml ammo.items." + i.id() + ": the ordinary item " + i.material()
                            + " is already used by other ammo; put in a turret, it counts as the first one");
                }
                plainMaterials.add(i.material());
            }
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
                a.getBoolean("trusted-can-withdraw", false),
                a.getBoolean("starting-ammo-only-new-items", true),
                java.util.Collections.unmodifiableMap(items));
    }

    /** Reads a type's {@code ammo:} section. */
    public TypeAmmo readType(ConfigurationSection s, List<String> problems, String where) {
        if (s == null) {
            return TypeAmmo.NONE;
        }
        List<String> accepted = new ArrayList<>();
        for (String raw : s.getStringList("items")) {
            String id = raw.trim().toLowerCase(Locale.ROOT);
            if (!items.containsKey(id)) {
                problems.add(where + ".ammo.items: '" + raw + "' is not in ammo.items of config.yml, skipped");
            } else if (!accepted.contains(id)) {
                accepted.add(id);
            }
        }
        if (accepted.isEmpty() && !s.getStringList("items").isEmpty()) {
            problems.add(where + ".ammo.items: none can be used, accepting all ammo");
        }
        long perShot = s.getLong("rounds-per-shot", 1);
        if (perShot < 1) {
            problems.add(where + ".ammo.rounds-per-shot: " + perShot + " must be above 0, using 1");
            perShot = 1;
        }
        long starting = Math.max(0, s.getLong("starting-ammo", 0));
        return new TypeAmmo(s.getBoolean("required", false), List.copyOf(accepted), perShot, starting);
    }

    /** The name from the file, or "" (then the language files name it) when it is missing or blank. */
    static String blankIfUnset(String name) {
        return name == null || name.isBlank() ? "" : name;
    }
}
