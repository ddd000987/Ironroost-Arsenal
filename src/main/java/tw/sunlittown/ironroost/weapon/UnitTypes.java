package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.core.UnitKind;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/** What reading a turret file and a drone file have in common. */
public final class UnitTypes {

    /** Keys of a weapon file that are about the weapon itself and are not passed on to the unit types using it. */
    static final Set<String> WEAPON_ONLY = Set.of("id", "behavior", "enabled", "levels");

    private UnitTypes() {
    }

    /**
     * The weapon a unit file names with {@code weapon: <id>}, checked: it exists, and its behavior works on this
     * kind of unit. Null (with an error) otherwise.
     */
    public static WeaponDef weapon(ConfigurationSection unit, String file, UnitKind kind,
                                   Function<String, WeaponDef> weapons, Function<String, WeaponBehavior> behaviors,
                                   List<String> problems) {
        String id = unit.getString("weapon", "").trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "weapon", null,
                    "is missing; name a weapon from weapons/ (weapon: <id>). This file is skipped"));
            return null;
        }
        WeaponDef w = weapons.apply(id);
        if (w == null) {
            ConfigProblems.error(problems, ConfigProblems.format(file, "weapon", id,
                    "is not a weapon in weapons/; check the id inside the weapon file. This file is skipped"));
            return null;
        }
        WeaponBehavior b = behaviors.apply(w.behavior());
        if (b == null || !b.kinds().contains(kind)) {
            Set<String> kinds = new TreeSet<>();
            if (b != null) {
                b.kinds().forEach(k -> kinds.add(k.name().toLowerCase(Locale.ROOT)));
            }
            ConfigProblems.error(problems, ConfigProblems.format(file, "weapon", id,
                    "uses behavior '" + w.behavior() + "', which " + (kinds.isEmpty() ? "no unit" : "only " + String.join(" and ", kinds) + "s")
                            + " can carry, not " + kind.name().toLowerCase(Locale.ROOT) + "s; pick another weapon. This file is skipped"));
            return null;
        }
        return w;
    }

    /**
     * The weapon's values with the unit file laid over them: every value the unit file sets wins, sections are
     * merged key by key, and lists are replaced, never joined. Features read their own sections ({@code ammo},
     * {@code effects}, {@code siege} …) from this.
     */
    public static ConfigurationSection merged(WeaponDef weapon, ConfigurationSection unit) {
        MemoryConfiguration out = new MemoryConfiguration();
        if (weapon != null) {
            copy(weapon.section(), out, true);
        }
        copy(unit, out, false);
        chooseAmmo(unit, out);
        return out;
    }

    /**
     * {@code ammo.items} and {@code ammo.accept-all} are two ways to say which ammo is taken: the one the unit file
     * sets replaces the other one of the weapon, so they don't end up together.
     */
    private static void chooseAmmo(ConfigurationSection unit, MemoryConfiguration out) {
        ConfigurationSection ammo = unit.getConfigurationSection("ammo");
        if (ammo == null) {
            return;
        }
        if (ammo.getBoolean("accept-all", false) && !ammo.contains("items")) {
            out.set("ammo.items", null);
        } else if (!ammo.getStringList("items").isEmpty() && !ammo.contains("accept-all")) {
            out.set("ammo.accept-all", null);
        }
    }

    private static void copy(ConfigurationSection from, MemoryConfiguration to, boolean fromWeapon) {
        for (String key : from.getKeys(true)) {
            String top = key.contains(".") ? key.substring(0, key.indexOf('.')) : key;
            if (fromWeapon && WEAPON_ONLY.contains(top)) {
                continue;
            }
            if (from.isConfigurationSection(key)) {
                if (!to.isConfigurationSection(key)) {
                    to.createSection(key);
                }
            } else {
                to.set(key, from.get(key));
            }
        }
    }
}
