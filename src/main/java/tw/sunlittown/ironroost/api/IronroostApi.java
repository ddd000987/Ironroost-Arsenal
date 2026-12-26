package tw.sunlittown.ironroost.api;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Ironroost-Arsenal's public API. Get it with {@link #get()} once Ironroost-Arsenal is enabled (add it to {@code depend} or
 * {@code softdepend} in your plugin.yml). Every method is for the server's main thread.
 *
 * <p>It has its own version, {@link #VERSION}: a new minor version only adds things, so code written for 1.0 keeps
 * working with every 1.x. Queries read what this server holds in memory and never wait for the database. Events are
 * in {@code tw.sunlittown.ironroost.api.event}; a cancelled event has no other effect (nothing is paid, given or
 * changed; only a refused hit's ammo stays paid).
 */
public interface IronroostApi {

    /**
     * The API version, MAJOR.MINOR. 1.1 added the guns: {@link #gun}, {@link #heldGun}, {@link #gunTypes} and the gun
     * events. 1.2 added {@link #registerProtection}, the item, turret and drone actions and the events before a turret
     * is placed, a drone comes out and a unit's damage. 1.3 added {@link #removeTurret}, {@link #putAwayDrone},
     * {@link #repair}, the event of damage to a turret and how a turret was removed.
     */
    String VERSION = "1.3";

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

    /**
     * Adds another plugin's protection rules (API 1.2). They stay over {@code /ars reload} and are gone when
     * {@code plugin} is disabled.
     *
     * @return false if the name is already used, ignoring case (WorldGuard, Towny, Lands and GriefPrevention always
     * are), or the plugin isn't enabled
     * @throws IllegalStateException off the main thread
     */
    boolean registerProtection(Plugin plugin, ProtectionProvider provider);

    // The actions below (API 1.2) check no permission, take no payment and send no message. Each throws
    // IllegalStateException off the main thread.

    /** A new gun as {@code /ars gun give} makes it; empty for an unknown type or with guns switched off. */
    Optional<ItemStack> createGun(String type);

    /** A new turret item as {@code /ars turret give} makes it; empty for an unknown type or a level it doesn't have. */
    Optional<ItemStack> createTurret(String type, int level);

    /**
     * A stack of an ammo kind, or a bag or the infinite ammo box, as {@code /ars turret giveammo} makes it, its texts in
     * the default language. Empty for an unknown code or an amount that isn't 1 up to what one stack holds.
     */
    Optional<ItemStack> createAmmo(String kind, int amount);

    /**
     * Sets the level of a turret on this server, as {@code /ars turret setlevel} does.
     *
     * @return false for an unknown turret or a level its type doesn't have
     */
    boolean setTurretLevel(UUID unitId, int level);

    /**
     * Adds rounds to a turret or drone this server holds, up to its capacity. {@code kind} is an ammo code it takes; the
     * rounds are free rounds, as set by command: they are fired but never come out as items.
     *
     * @return true if any were added
     */
    boolean addAmmo(UUID unitId, String kind, long rounds);

    /**
     * Removes a turret of this server and its block (API 1.3). Nothing is given back: neither its item nor its ammo. Its
     * chunk is loaded if it isn't. {@code TurretRemoveEvent} is called, with the cause {@code API}.
     *
     * @return false for an unknown turret
     */
    boolean removeTurret(UUID unitId);

    /**
     * Puts away the drone a player has out (API 1.3); it stays away until they ask for it.
     *
     * @return false if they have none out here, or it is breaking down
     */
    boolean putAwayDrone(UUID owner);

    /**
     * Gives a turret or drone this server holds all its health back (API 1.3). No {@code RepairEvent} is called. A
     * drone that broke down and lies on the ground, or is an item, isn't one this server holds.
     *
     * @return false if nothing changed: an unknown unit, one that isn't hurt or is breaking down, or a turret without
     * health or without its block
     */
    boolean repair(UUID unitId);

    /**
     * Unlocks a drone type for a player, online or not, as {@code /ars drone unlock} does. The future completes on the
     * main thread: false if nothing changed (unknown type or player, already unlocked, the player is on another server,
     * their data isn't loaded yet, or the database failed).
     */
    CompletableFuture<Boolean> unlockDrone(UUID player, String type);

    /** Locks a drone type again, as {@code /ars drone lock} does; otherwise like {@link #unlockDrone}. */
    CompletableFuture<Boolean> lockDrone(UUID player, String type);

    /**
     * Sets every upgrade of a player's drone to a level, as {@code /ars drone setlevel} does; a level above the highest
     * sets the highest. Otherwise like {@link #unlockDrone}; false for a level below 1.
     */
    CompletableFuture<Boolean> setDroneLevel(UUID player, String type, int level);
}
