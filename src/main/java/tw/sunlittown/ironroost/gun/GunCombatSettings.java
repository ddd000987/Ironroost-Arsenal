package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.gun.damage.DamageRules;
import tw.sunlittown.ironroost.gun.damage.HitZones;

import java.util.List;

/**
 * What config.yml {@code guns:} says about shooting (G02): friendly fire, the projectile limit, the damage rules and
 * the hit zones (the bundled {@code gun-hitboxes.yml} with config.yml's {@code guns.hitboxes} on top).
 *
 * @param friendlyFire   false = no damage to players of the shooter's own town, nation, allies or land, or on their
 *                       drone friends list, nor to the shooter's or their friends' pets (plan 5.2)
 * @param maxProjectiles bullets in the air on the whole server at once (plan V11)
 */
public record GunCombatSettings(boolean friendlyFire, int maxProjectiles, DamageRules damage, HitZones hitZones) {

    public static final GunCombatSettings DEFAULTS = new GunCombatSettings(false, 200, DamageRules.DEFAULTS, HitZones.NONE);

    public static GunCombatSettings read(ConfigurationSection guns, ConfigurationSection bundledHitboxes,
                                         List<String> problems) {
        ConfigurationSection s = guns;
        boolean ff = s != null && s.getBoolean("friendly-fire", false);
        int max = s == null ? 200 : s.getInt("max-projectiles-in-air", 200);
        if (max < 1 || max > 10_000) {
            problems.add(ConfigProblems.format("config.yml", "guns.max-projectiles-in-air",
                    s.get("max-projectiles-in-air"), "must be from 1 to 10000; using 200"));
            max = 200;
        }
        DamageRules rules = DamageRules.read(s == null ? null : s.getConfigurationSection("damage"), problems);
        HitZones zones = HitZones.read(bundledHitboxes, s == null ? null : s.getConfigurationSection("hitboxes"), problems);
        return new GunCombatSettings(ff, max, rules, zones);
    }
}
