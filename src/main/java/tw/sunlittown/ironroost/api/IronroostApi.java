package tw.sunlittown.ironroost.api;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Ironroost-Arsenal's public API (plan 7.3). Get it with {@link #get()} once Ironroost-Arsenal is enabled (add it to {@code depend} or
 * {@code softdepend} in your plugin.yml). Every method is for the server's main thread.
 *
 * <p>It has its own version, {@link #VERSION}: a new minor version only adds things, so code written for 1.0 keeps
 * working with every 1.x. Queries read what this server holds in memory and never wait for the database. Events are
 * in {@code tw.sunlittown.ironroost.api.event}; a cancelled event has no other effect (nothing is paid, given or
 * changed).
 */
public interface IronroostApi {

    /** The API version, MAJOR.MINOR. 1.1 added the guns: {@link #gun}, {@link #heldGun}, {@link #gunTypes} and the gun events. */
    String VERSION = "1.1";

    /** The API, or empty when Ironroost-Arsenal isn't enabled. */
    static Optional<IronroostApi> get() {
        try {
            var reg = Bukkit.getServicesManager().getRegistration(IronroostApi.class);
            return reg == null ? Optional.empty() : Optional.ofNullable(reg.getProvider());
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** {@link #VERSION} of the Ironroost-Arsenal that is running. */
    String version();

    /** This server's id ({@code standalone} with SQLite). */
    String serverId();

    /** The turrets this player owns on this server. */
    List<UnitView> turrets(UUID owner);

    /**
     * The drones of a player who is online on this server and whose data is loaded (empty while it is still being
     * read, or when they are on another server).
     */
    List<UnitView> drones(UUID owner);

    /** The drone this player has out now, if any. */
    Optional<UnitView> activeDrone(UUID owner);

    /** One unit by id, if this server holds it. */
    Optional<UnitView> unit(UUID unitId);

    /** The drone types and turret types in use. */
    List<String> droneTypes();

    List<String> turretTypes();

    /**
     * Adds a drone weapon behavior: any weapon file in weapons/ with {@code behavior: <id>}, and the drone files using
     * that weapon, then fire with it. An id can be registered once per server start. The weapon never pays, wears or
     * destroys anything itself: it calls {@code shot.fired()} for each action that really happened, and Ironroost-Arsenal pays
     * for exactly those. The weapon aims at enemies picked by Ironroost-Arsenal's target rules. Register in your onEnable; Ironroost-Arsenal reads its files again once every plugin is enabled, and
     * /ars reload reads them again later.
     *
     * @return false if the id is already used by Ironroost-Arsenal's own weapons or another plugin's
     */
    boolean registerDroneWeapon(String id, CustomDroneWeapon weapon);

    /** True if the player's drone data is loaded here (they can summon, buy and upgrade). */
    boolean ready(Player player);

    /**
     * The gun an item is, as the item says (API 1.1): empty for anything that isn't a gun of a type this server knows.
     * The gun a player is firing may have used rounds not yet written onto its item; {@link #heldGun} has those.
     */
    Optional<GunView> gun(ItemStack item);

    /**
     * The gun in an online player's main hand as Ironroost-Arsenal has it now, with rounds fired since its item was last
     * written and whether it is being reloaded (API 1.1). Empty when they hold no gun.
     */
    Optional<GunView> heldGun(Player player);

    /** The gun types in use (the file names in guns/), API 1.1. */
    List<String> gunTypes();
}
