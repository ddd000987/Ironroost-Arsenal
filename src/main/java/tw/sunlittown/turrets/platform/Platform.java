package tw.sunlittown.turrets.platform;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.menu.MenuView;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Collection;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Everything the plugin needs from the server. {@link BukkitPlatform} is the real one; tests use a stand-in,
 * so the whole plugin can be run and checked without a Minecraft server.
 */
public interface Platform {

    Logger logger();

    Path dataFolder();

    /** A file packed in the plugin jar, or null. */
    InputStream resource(String path);

    /** A new, separate copy of the settings in this YAML text, with its comments (tests keep what they have read before). */
    default YamlConfiguration yaml(String text) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().parseComments(true);
        y.loadFromString(text);
        return y;
    }

    /** Runs the task every {@code periodTicks}; returns something that stops it. */
    Runnable repeat(Runnable task, long periodTicks);

    /** Runs off the main thread (for file writes). */
    void async(Runnable task);

    /**
     * Runs on the main thread: at once when called on it, otherwise as soon as the server gets to it (results of
     * database work that change game state come back this way).
     */
    default void sync(Runnable task) {
        task.run();
    }

    /** True if this is the server's main thread. */
    boolean isMainThread();

    Player player(UUID id);

    /** The living entity (players included) with this id in a loaded world, or null. */
    default org.bukkit.entity.LivingEntity living(UUID id) { return player(id); }

    Player player(String name);

    Collection<? extends Player> onlinePlayers();

    /** True if the name is a block a player can place. */
    boolean isPlaceableBlock(String material);

    WorldBridge worlds();

    Damager damager();

    Effects effects();

    TurretItems items();

    Icons icons();

    void openMenu(Player player, MenuView view);

    void closeMenu(Player player);

    /** The menu page the player has open now, or null. */
    default MenuView shownMenu(Player player) {
        return null;
    }

    /**
     * Closes the open menu and asks the player to type one line. {@code answer} gets the text, or null when they
     * cancel, on the main thread; it is never called when they press Escape or leave.
     */
    default void askText(Player player, TextPrompt prompt, java.util.function.Consumer<String> answer) {
    }

    /** Runs a task on the main thread on the next server tick (after the event being handled has ended). */
    default void nextTick(Runnable task) {
        sync(task);
    }

    /**
     * Calls one of Ironroost-Arsenal's API events for other plugins (main thread). Returns the event, so a cancellable one can
     * be checked. A plugin's listener that throws never stops Ironroost-Arsenal: the server logs it.
     */
    default <E extends org.bukkit.event.Event> E callEvent(E event) {
        return event;
    }

    /** True if some plugin listens to this event, so that an event costly to make is only made when it is heard. */
    default boolean listening(org.bukkit.event.HandlerList handlers) {
        return handlers.getRegisteredListeners().length > 0;
    }

    /**
     * Declares a permission that is made from a name in the files (a drone type, a group), so nobody has it unless it
     * is given: a permission no plugin declared is true for every operator. Does nothing when it is declared already.
     */
    default void declarePermission(String node, String description) {
    }

    /** Teleports a player to stand on top of the block. */
    void teleport(Player player, tw.sunlittown.turrets.model.BlockPos pos);

    /**
     * True when Ironroost-Arsenal may open a port of its own (the gun resource pack's web server, {@code delivery: self-host}).
     * A real server may; the test platform doesn't unless a test asks, so tests never bind ports by accident.
     */
    default boolean mayOpenPorts() {
        return true;
    }

    /** True if a plugin of this name is installed and enabled (for /ars status). */
    default boolean hasPlugin(String name) {
        return false;
    }

    /** The plugin's version (for the database's record of who set up which tables). */
    default String pluginVersion() {
        return "dev";
    }

    /** The wall-clock time in milliseconds. Tests set their own. */
    default long nowMillis() {
        return System.currentTimeMillis();
    }

    /** A player who has been on this server before (online or not), by name; or null. */
    record KnownPlayer(UUID id, String name) {
    }

    KnownPlayer knownPlayer(String name);

    /** The same by id: null if this server has never seen them. */
    default KnownPlayer knownPlayer(UUID id) {
        return null;
    }

    /** The item name (e.g. FLINT_AND_STEEL) in a player's main hand or off hand, or null if empty. */
    String heldItem(Player player, boolean offHand);

    /** Towny, if it is installed; otherwise a bridge that knows no towns. */
    TownBridge towns();

    /** WorldGuard, if it is installed; otherwise a bridge that knows no regions. */
    default RegionBridge regions() {
        return RegionBridge.NONE;
    }

    /**
     * Hooks for the protection plugins besides WorldGuard and Towny (Lands, GriefPrevention) that are installed; empty
     * when none is.
     */
    default java.util.List<tw.sunlittown.ironroost.hooks.ProtectionHook> protectionHooks() {
        return java.util.List.of();
    }

    /** True if the world's own setting lets players fight each other there (true for an unknown world). */
    default boolean worldPvp(String world) {
        return true;
    }

    /** Players' inventories (ammo, upgrade costs). */
    PlayerItems inventories();

    /** The floating text above turrets. */
    Holograms holograms();

    /** Armour, shields, potion effects, pushes, console commands. */
    EntityActions actions();

    /** Shells, blasts, damage numbers, turret heads. */
    Visuals visuals();

    /** Players' money through Vault; {@link Wallet#NONE} when there's no economy plugin. */
    default Wallet wallet() {
        return Wallet.NONE;
    }

    /** Drone bodies in the world; {@link tw.sunlittown.ironroost.drone.DroneBodies#NONE} where drones can't be shown. */
    default tw.sunlittown.ironroost.drone.DroneBodies droneBodies() {
        return tw.sunlittown.ironroost.drone.DroneBodies.NONE;
    }

    /** Players at the controls of their drone; {@link tw.sunlittown.ironroost.drone.DroneSeats#NONE} where that can't be done. */
    default tw.sunlittown.ironroost.drone.DroneSeats droneSeats() {
        return tw.sunlittown.ironroost.drone.DroneSeats.NONE;
    }

    /** The drone controller item. */
    default tw.sunlittown.ironroost.drone.DroneItems droneItems() {
        return tw.sunlittown.ironroost.drone.DroneItems.NONE;
    }

    /** Gun items and what guns need from players; {@link tw.sunlittown.ironroost.gun.GunPort#NONE} where guns can't be used. */
    default tw.sunlittown.ironroost.gun.GunPort guns() {
        return tw.sunlittown.ironroost.gun.GunPort.NONE;
    }

    /** Asks the server whether a player (online or not) has a permission; null if it can't tell now. */
    default Boolean offlinePermission(UUID player, String permission) {
        Player p = player(player);
        return p == null ? null : p.hasPermission(permission);
    }
}
