package tw.sunlittown.ironroost.hooks;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * GriefPrevention, without linking against it: every call goes through reflection on its public classes, so
 * Ironroost-Arsenal loads and runs the same whether it is installed or not. A claim that GriefPrevention keeps free of PvP
 * spares players, and an animal in a claim is only hurt by units of players with container trust there (as
 * GriefPrevention itself protects claimed animals). If a call fails, the answers are unknown for a minute, then it
 * tries again.
 *
 * <p>Uses: the fields {@code GriefPrevention.instance} and {@code dataStore}; {@code DataStore.getClaimAt(Location,
 * boolean, Claim)}; {@code GriefPrevention.pvpRulesApply(World)} and {@code claimIsPvPSafeZone(Claim)};
 * {@code Claim.checkPermission(UUID, ClaimPermission, Event)}; {@code ClaimPermission.Container} and {@code Build} (package
 * {@code me.ryanhamshire.GriefPrevention}, checked against GriefPrevention dfb0003, November 2026). Not yet tried on
 * a server with GriefPrevention.
 */
public final class GriefPreventionHook implements ProtectionHook {

    static final long RETRY_MILLIS = 60_000;

    private final Logger logger;
    private final RetryGate gate;
    private Field instance, dataStore;
    private Method getClaimAt, pvpRulesApply, claimIsPvPSafeZone, checkPermission;
    private Object container;
    private Object build;

    private GriefPreventionHook(Logger logger, LongSupplier clock) {
        this.logger = logger;
        this.gate = new RetryGate(clock, RETRY_MILLIS);
    }

    /** The hook for the installed GriefPrevention, or null if it isn't installed or doesn't fit. */
    public static GriefPreventionHook find(Logger logger) {
        Plugin gp;
        try {
            gp = Bukkit.getPluginManager().getPlugin("GriefPrevention");
        } catch (RuntimeException e) {
            return null;
        }
        if (gp == null || !gp.isEnabled()) {
            return null;
        }
        return create(gp.getClass().getClassLoader(), logger, System::currentTimeMillis);
    }

    /** Builds the hook from GriefPrevention's classes in {@code cl}; null (logged) if they don't fit. */
    public static GriefPreventionHook create(ClassLoader cl, Logger logger, LongSupplier clock) {
        GriefPreventionHook h = new GriefPreventionHook(logger, clock);
        try {
            String pkg = "me.ryanhamshire.GriefPrevention.";
            Class<?> main = Class.forName(pkg + "GriefPrevention", true, cl);
            Class<?> store = Class.forName(pkg + "DataStore", true, cl);
            Class<?> claim = Class.forName(pkg + "Claim", true, cl);
            Class<?> permission = Class.forName(pkg + "ClaimPermission", true, cl);
            Class<?> event = Class.forName("org.bukkit.event.Event", true, cl);
            h.instance = main.getField("instance");
            h.dataStore = main.getField("dataStore");
            h.getClaimAt = store.getMethod("getClaimAt", Location.class, boolean.class, claim);
            h.pvpRulesApply = main.getMethod("pvpRulesApply", World.class);
            h.claimIsPvPSafeZone = main.getMethod("claimIsPvPSafeZone", claim);
            h.checkPermission = claim.getMethod("checkPermission", UUID.class, permission, event);
            Object c = null;
            for (Object constant : permission.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals("Container")) {
                    c = constant;
                }
            }
            if (c == null) {
                throw new NoSuchFieldException("ClaimPermission.Container");
            }
            h.container = c;
            for (Object constant : permission.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals("Build")) {
                    h.build = constant; // gun explosions (G05); without it they break nothing in claims
                }
            }
            logger.info("Found GriefPrevention; PvP-safe claims and claimed animals are respected.");
            return h;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.warning("Found GriefPrevention, but its version doesn't match; its claims aren't checked: " + e);
            return null;
        }
    }

    @Override
    public String name() {
        return "GriefPrevention";
    }

    @Override
    public boolean failing() {
        return gate.closed();
    }

    private interface Call {
        Answer run() throws ReflectiveOperationException;
    }

    private Answer ask(Call call) {
        if (gate.closed()) {
            return Answer.UNKNOWN;
        }
        try {
            Answer a = call.run();
            if (gate.succeeded()) {
                logger.info("GriefPrevention works again.");
            }
            return a;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (gate.failed()) {
                logger.warning("Calling GriefPrevention failed; until it works again units leave players and claimed "
                        + "animals alone. Trying again every " + RETRY_MILLIS / 1000 + " seconds: " + e);
            }
            return Answer.UNKNOWN;
        }
    }

    private Object claimAt(Object gp, Location at) throws ReflectiveOperationException {
        Object store = dataStore.get(gp);
        return store == null ? null : Reflect.call(getClaimAt, store, at, false, null);
    }

    @Override
    public Answer pvp(UUID owner, Location at) {
        if (at == null || at.getWorld() == null) {
            return Answer.ALLOW;
        }
        return ask(() -> {
            Object gp = instance.get(null);
            if (gp == null) {
                throw new IllegalStateException("GriefPrevention isn't started");
            }
            if (!Boolean.TRUE.equals(Reflect.call(pvpRulesApply, gp, at.getWorld()))) {
                return Answer.ALLOW; // GriefPrevention leaves PvP in this world to the world's own setting
            }
            Object claim = claimAt(gp, at);
            if (claim != null && Boolean.TRUE.equals(Reflect.call(claimIsPvPSafeZone, gp, claim))) {
                return Answer.DENY;
            }
            return Answer.ALLOW;
        });
    }

    @Override
    public Answer harmAnimal(UUID owner, LivingEntity animal) {
        Location at = animal.getLocation();
        if (at == null || at.getWorld() == null) {
            return Answer.ALLOW;
        }
        return ask(() -> {
            Object gp = instance.get(null);
            if (gp == null) {
                throw new IllegalStateException("GriefPrevention isn't started");
            }
            Object claim = claimAt(gp, at);
            if (claim == null) {
                return Answer.ALLOW;
            }
            // null means allowed; anything else is the reason it isn't
            return Reflect.call(checkPermission, claim, owner, container, null) == null ? Answer.ALLOW : Answer.DENY;
        });
    }

    /** A gun explosion of this player may break a block in a claim only where they have build trust (G05). */
    @Override
    public Answer build(UUID player, Location at) {
        if (at == null || at.getWorld() == null) {
            return Answer.ALLOW;
        }
        if (build == null) {
            return Answer.UNKNOWN;
        }
        return ask(() -> {
            Object gp = instance.get(null);
            if (gp == null) {
                throw new IllegalStateException("GriefPrevention isn't started");
            }
            Object claim = claimAt(gp, at);
            if (claim == null) {
                return Answer.ALLOW;
            }
            return Reflect.call(checkPermission, claim, player, build, null) == null ? Answer.ALLOW : Answer.DENY;
        });
    }
}
