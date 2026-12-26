package tw.sunlittown.turrets.platform;

import tw.sunlittown.ironroost.hooks.RetryGate;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Talks to WorldGuard without linking against it: every call goes through reflection, so the plugin loads
 * and runs the same whether WorldGuard is installed or not. If WorldGuard's API doesn't match at start, the
 * bridge logs once and acts as if WorldGuard weren't there. If a call fails later, every spot counts as
 * PvP off for a minute (turrets leave players alone), and then it tries again.
 *
 * <p>Uses these public methods: WorldGuard.getInstance(), getPlatform(); WorldGuardPlatform.getRegionContainer();
 * RegionContainer.createQuery(); RegionQuery.queryState(Location, LocalPlayer, StateFlag...),
 * getApplicableRegions(Location); ProtectedRegion.getId() (an ApplicableRegionSet is iterated as the regions it
 * holds); BukkitAdapter.adapt(org.bukkit.Location); the field Flags.PVP.
 */
public final class WorldGuardBridge implements RegionBridge {

    static final long RETRY_MILLIS = 60_000;

    private final Logger logger;
    private final RetryGate gate;
    private java.util.function.Function<java.util.UUID, org.bukkit.entity.Player> players = org.bukkit.Bukkit::getPlayer;
    private Object container, pvpFlags, breakFlags, explosionFlags, wgPlugin;
    private Method createQuery, queryState, applicableRegions, regionId, adapt, testBuild, wrapPlayer;

    private WorldGuardBridge(Logger logger, LongSupplier clock) {
        this.logger = logger;
        this.gate = new RetryGate(clock, RETRY_MILLIS);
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
        return create(wg.getClass().getClassLoader(), logger, System::currentTimeMillis);
    }

    /** Builds the bridge from WorldGuard's classes in {@code cl}; {@link RegionBridge#NONE} (logged) if they don't fit. */
    public static RegionBridge create(ClassLoader cl, Logger logger, LongSupplier clock) {
        return create(cl, logger, clock, null);
    }

    /** As {@link #create(ClassLoader, Logger, LongSupplier)}, finding online players with {@code players} (tests). */
    public static RegionBridge create(ClassLoader cl, Logger logger, LongSupplier clock,
                                      java.util.function.Function<java.util.UUID, org.bukkit.entity.Player> players) {
        WorldGuardBridge b = new WorldGuardBridge(logger, clock);
        if (players != null) {
            b.players = players;
        }
        try {
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard", true, cl);
            Class<?> platformClass = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform", true, cl);
            Class<?> containerClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer", true, cl);
            Class<?> queryClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionQuery", true, cl);
            Class<?> regionClass = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion", true, cl);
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
            b.queryState = queryClass.getMethod("queryState", weLocation, localPlayer, flagArray);
            b.applicableRegions = queryClass.getMethod("getApplicableRegions", weLocation);
            b.regionId = regionClass.getMethod("getId");
            b.adapt = adapter.getMethod("adapt", Location.class);
            b.pvpFlags = flagArray(stateFlag, flags, "PVP");
            if (b.container == null) {
                throw new IllegalStateException("WorldGuard has no region container yet");
            }
            b.findBuildCheck(cl, queryClass, stateFlag, flags);
            logger.info("Found WorldGuard; regions with pvp denied are respected.");
            return b;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.warning("Found WorldGuard, but its version doesn't match; its regions aren't checked: " + e);
            return NONE;
        }
    }

    /**
     * The build check for gun explosions: {@code WorldGuardPlugin.inst().wrapPlayer(Player)} and
     * {@code RegionQuery.testBuild(Location, RegionAssociable, StateFlag...)} with the flag {@code Flags.BLOCK_BREAK}, as
     * WorldGuard itself asks when a player breaks a block. {@code Flags.OTHER_EXPLOSION} is asked on its own: it is
     * allowed unless a region denies it, so inside the build check it would let everybody build everywhere.
     * Missing in an older WorldGuard: then gun explosions break no blocks (pvp checks still work).
     */
    private void findBuildCheck(ClassLoader cl, Class<?> queryClass, Class<?> stateFlag, Class<?> flags) {
        try {
            Class<?> pluginClass = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin", true, cl);
            wgPlugin = pluginClass.getMethod("inst").invoke(null);
            wrapPlayer = pluginClass.getMethod("wrapPlayer", org.bukkit.entity.Player.class);
            for (Method m : queryClass.getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (m.getName().equals("testBuild") && p.length == 3 && p[2] == stateFlag.arrayType()
                        && p[1].isAssignableFrom(wrapPlayer.getReturnType())) {
                    testBuild = m;
                }
            }
            if (testBuild == null) {
                throw new NoSuchMethodException("RegionQuery.testBuild(Location, RegionAssociable, StateFlag...)");
            }
            breakFlags = flagArray(stateFlag, flags, "BLOCK_BREAK");
            explosionFlags = flagArray(stateFlag, flags, "OTHER_EXPLOSION");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            testBuild = null;
            logger.warning("WorldGuard's build check isn't there in this version; gun explosions won't break blocks: " + e);
        }
    }

    private static Object flagArray(Class<?> stateFlag, Class<?> flags, String name) throws ReflectiveOperationException {
        Object array = Array.newInstance(stateFlag, 1);
        Array.set(array, 0, flags.getField(name).get(null));
        return array;
    }

    /** True if a flag is set to deny at the spot. A flag nobody set has no state (or its default), which is no refusal. */
    private boolean denied(Object query, Object at, Object player, Object flags) throws ReflectiveOperationException {
        return "DENY".equals(String.valueOf(queryState.invoke(query, at, player, flags)));
    }

    @Override
    public Boolean canBuild(java.util.UUID player, Location at) {
        if (at == null || at.getWorld() == null) {
            return true;
        }
        if (testBuild == null || gate.closed()) {
            return null;
        }
        org.bukkit.entity.Player p;
        try {
            p = players.apply(player);
        } catch (RuntimeException e) {
            p = null;
        }
        if (p == null) {
            return null; // WorldGuard judges a member by the online player
        }
        try {
            Object local = wrapPlayer.invoke(wgPlugin, p);
            Object query = createQuery.invoke(container);
            Object spot = adapt.invoke(null, at);
            boolean allowed = Boolean.TRUE.equals(testBuild.invoke(query, spot, local, breakFlags))
                    && !denied(query, spot, local, explosionFlags);
            worked();
            return allowed;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed(e);
            return null;
        }
    }

    @Override
    public boolean failing() {
        return gate.closed();
    }

    private void failed(Throwable e) {
        Throwable cause = e instanceof InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : e;
        if (gate.failed()) {
            logger.warning("Calling WorldGuard failed; until it works again turrets don't target players. "
                    + "Trying again every " + RETRY_MILLIS / 1000 + " seconds: " + cause);
        }
    }

    private void worked() {
        if (gate.succeeded()) {
            logger.info("WorldGuard works again.");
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
            boolean off = denied(query, adapt.invoke(null, at), null, pvpFlags);
            worked();
            return off;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed(e);
            return true;
        }
    }

    /**
     * The ids of the regions at this spot (WorldGuard keeps them in lower case), without {@code __global__}, which
     * WorldGuard never lists as a region at a spot. Null while WorldGuard's calls fail.
     */
    @Override
    public Set<String> regionIds(Location at) {
        if (at == null || at.getWorld() == null) {
            return Set.of();
        }
        if (gate.closed()) {
            return null;
        }
        try {
            Object query = createQuery.invoke(container);
            Object set = applicableRegions.invoke(query, adapt.invoke(null, at));
            Set<String> ids = new HashSet<>();
            if (set != null) {
                for (Object region : (Iterable<?>) set) {
                    Object id = regionId.invoke(region);
                    if (id != null) {
                        ids.add(id.toString().toLowerCase(Locale.ROOT));
                    }
                }
            }
            worked();
            return ids;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed(e);
            return null;
        }
    }
}
