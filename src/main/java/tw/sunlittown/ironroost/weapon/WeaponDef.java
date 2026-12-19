package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.ConfigurationSection;

/**
 * One weapon from {@code weapons/<id>.yml}: its behavior and its own values (damage, cooldown, ammo, effects
 * and the behavior's own section). Unit types point at a weapon with {@code weapon: <id>} and may override any
 * of its values (see {@link StatLayers}).
 *
 * @param id       stable lowercase id; never the display name
 * @param behavior the behavior id, lowercase
 * @param file     where it came from, for messages ({@code weapons/burst.yml})
 * @param section  the whole file, read-only by convention
 */
public record WeaponDef(String id, String behavior, String file, ConfigurationSection section) {
}
