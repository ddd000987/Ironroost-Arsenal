package tw.sunlittown.turrets.platform;

import tw.sunlittown.ironroost.hooks.RetryGate;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Talks to WorldGuard without linking against it: every call goes through reflection, so the plugin loads
 * and runs the same whether WorldGuard is installed or not. If WorldGuard's API doesn't match at start, the
 * bridge logs once and acts as if WorldGuard weren't there. If a call fails later, every spot counts as
 * PvP off for a minute (turrets leave players alone), and then it tries again.
 *
 * <p>Uses these public methods: WorldGuard.getInstance(), getPlatform(); WorldGuardPlatform.getRegionContainer();
 * RegionContainer.createQuery(); RegionQuery.testState(Location, LocalPlayer, StateFlag...);
 * BukkitAdapter.adapt(org.bukkit.Location); the field Flags.PVP.
 */
public final class WorldGuardBridge implements RegionBridge {

    static final long RETRY_MILLIS = 60_000;

    private final Logger logger;
    private final RetryGate gate = new RetryGate(System::currentTimeMillis, RETRY_MILLIS);
    private Object container, pvpFlags;
    private Method createQuery, testState, adapt;

    private WorldGuardBridge(Logger logger) {
        this.logger = logger;
    }

    /** The bridge for the installed WorldGuard, or {@link RegionBridge#NONE} if it isn't there or doesn't fit. */
    public static RegionBridge find(Logger logger) {
        Plugin wg;
        try {
            wg = Bukkit.getPluginManager().getPlugin("WorldGuard");
        } catch (RuntimeException e) {
            return NONE; // no server (tests) or no plugin manager yet
        }
        if (wg == null || !wg.isEnabled()) {
            return NONE;
        }
        WorldGuardBridge b = new WorldGuardBridge(logger);
        try {
            ClassLoader cl = wg.getClass().getClassLoader();
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard", true, cl);
            Class<?> platformClass = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform", true, cl);
            Class<?> containerClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer", true, cl);
            Class<?> queryClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionQuery", true, cl);
            Class<?> weLocation = Class.forName("com.sk89q.worldedit.util.Location", true, cl);
            Class<?> localPlayer = Class.forName("com.sk89q.worldguard.LocalPlayer", true, cl);
            Class<?> stateFlag = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag", true, cl);
            Class<?> flags = Class.forName("com.sk89q.worldguard.protection.flags.Flags", true, cl);
            Class<?> adapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", true, cl);
            Object instance = wgClass.getMethod("getInstance").invoke(null);
            Object platform = wgClass.getMethod("getPlatform").invoke(instance);
            b.container = platformClass.getMethod("getRegionContainer").invoke(platform);
            b.createQuery = containerClass.getMethod("createQuery");
            Class<?> flagArray = stateFlag.arrayType();
            b.testState = queryClass.getMethod("testState", weLocation, localPlayer, flagArray);
            b.adapt = adapter.getMethod("adapt", Location.class);
            Object pvp = flags.getField("PVP").get(null);
            Object array = Array.newInstance(stateFlag, 1);
            Array.set(array, 0, pvp);
            b.pvpFlags = array;
            logger.info("Found WorldGuard; regions with pvp denied are respected.");
            return b;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.warning("Found WorldGuard, but its version doesn't match; its regions aren't checked: " + e);
            return NONE;
        }
    }

    @Override
    public boolean active() {
        return true;
    }

    @Override
    public boolean pvpOff(Location at) {
        if (at == null || at.getWorld() == null) {
            return false;
        }
        if (gate.closed()) {
            return true;
        }
        try {
            Object query = createQuery.invoke(container);
            Object allowed = testState.invoke(query, adapt.invoke(null, at), null, pvpFlags);
            if (gate.succeeded()) {
                logger.info("WorldGuard works again.");
            }
            return Boolean.FALSE.equals(allowed);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (gate.failed()) {
                logger.warning("Calling WorldGuard failed; until it works again turrets don't target players. "
                        + "Trying again every " + RETRY_MILLIS / 1000 + " seconds: " + e);
            }
            return true;
        }
    }
}
