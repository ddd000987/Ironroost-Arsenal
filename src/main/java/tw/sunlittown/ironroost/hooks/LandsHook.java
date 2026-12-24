package tw.sunlittown.ironroost.hooks;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;
import tw.sunlittown.ironroost.target.Relation;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Lands, without linking against it: every call goes through reflection on Lands' public API, so Ironroost-Arsenal loads
 * and runs the same whether Lands is installed or not. If the API doesn't match at start, the hook logs once and Lands
 * is treated as not installed. If a call fails later, the answers are unknown for a minute (units leave players and
 * claimed animals alone), then it tries again.
 *
 * <p>Uses: {@code LandsIntegration.of(Plugin)}, {@code getArea(Location)}, {@code getLandPlayer(UUID)};
 * {@code Area.hasRoleFlag(UUID, RoleFlag)}; {@code OfflinePlayer.getLands()}; {@code MemberHolder.isTrusted(UUID)};
 * {@code Land.getNation()}; {@code Nation.getLands()}; the fields {@code Flags.ATTACK_PLAYER} and
 * {@code Flags.ATTACK_ANIMAL}, {@code Flags.BLOCK_BREAK} (package {@code me.angeschossen.lands.api}, checked against LandsAPI 67ec144,
 * May 2026). Not yet tried on a server with Lands.
 */
public final class LandsHook implements ProtectionHook {

    static final long RETRY_MILLIS = 60_000;

    private final Logger logger;
    private final RetryGate gate;
    private Object integration;
    private Class<?> flags;
    private Method getArea, getLandPlayer, hasRoleFlag, getLands, isTrusted, getNation, nationLands;

    private LandsHook(Logger logger, LongSupplier clock) {
        this.logger = logger;
        this.gate = new RetryGate(clock, RETRY_MILLIS);
    }

    /** The hook for the installed Lands, or null if it isn't installed or its API doesn't fit. */
    public static LandsHook find(Plugin self, Logger logger) {
        Plugin lands;
        try {
            lands = Bukkit.getPluginManager().getPlugin("Lands");
        } catch (RuntimeException e) {
            return null; // no server (tests)
        }
        if (lands == null || !lands.isEnabled()) {
            return null;
        }
        return create(lands.getClass().getClassLoader(), self, logger, System::currentTimeMillis);
    }

    /** Builds the hook from Lands' classes in {@code cl}; null (logged) if they don't fit. */
    public static LandsHook create(ClassLoader cl, Plugin self, Logger logger, LongSupplier clock) {
        LandsHook h = new LandsHook(logger, clock);
        try {
            String api = "me.angeschossen.lands.api.";
            Class<?> integrationClass = Class.forName(api + "LandsIntegration", true, cl);
            Class<?> areaClass = Class.forName(api + "land.Area", true, cl);
            Class<?> roleFlag = Class.forName(api + "flags.type.RoleFlag", true, cl);
            Class<?> offlinePlayer = Class.forName(api + "player.OfflinePlayer", true, cl);
            Class<?> memberHolder = Class.forName(api + "memberholder.MemberHolder", true, cl);
            Class<?> land = Class.forName(api + "land.Land", true, cl);
            Class<?> nation = Class.forName(api + "nation.Nation", true, cl);
            h.flags = Class.forName(api + "flags.type.Flags", true, cl);
            h.integration = integrationClass.getMethod("of", Plugin.class).invoke(null, self);
            h.getArea = integrationClass.getMethod("getArea", Location.class);
            h.getLandPlayer = integrationClass.getMethod("getLandPlayer", UUID.class);
            h.hasRoleFlag = areaClass.getMethod("hasRoleFlag", UUID.class, roleFlag);
            h.getLands = offlinePlayer.getMethod("getLands");
            h.isTrusted = memberHolder.getMethod("isTrusted", UUID.class);
            h.getNation = land.getMethod("getNation");
            h.nationLands = nation.getMethod("getLands");
            h.flags.getField("ATTACK_PLAYER");
            h.flags.getField("ATTACK_ANIMAL");
            if (h.integration == null) {
                throw new IllegalStateException("LandsIntegration.of returned nothing");
            }
            logger.info("Found Lands; its PvP rules, claimed animals and land members are respected.");
            return h;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.warning("Found Lands, but its version doesn't match; its lands aren't checked: " + e);
            return null;
        }
    }

    @Override
    public String name() {
        return "Lands";
    }

    @Override
    public boolean failing() {
        return gate.closed();
    }

    private interface Call<T> {
        T run() throws ReflectiveOperationException;
    }

    /** Runs a call to Lands, or answers null (unknown) while its calls fail. */
    private <T> T ask(Call<T> call, T whenFailing) {
        if (gate.closed()) {
            return whenFailing;
        }
        try {
            T out = call.run();
            if (gate.succeeded()) {
                logger.info("Lands works again.");
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (gate.failed()) {
                logger.warning("Calling Lands failed; until it works again units leave players and claimed animals alone. "
                        + "Trying again every " + RETRY_MILLIS / 1000 + " seconds: " + e);
            }
            return whenFailing;
        }
    }

    private Answer roleFlag(UUID owner, Location at, String flag) {
        if (at == null || at.getWorld() == null) {
            return Answer.ALLOW;
        }
        return ask(() -> {
            Object area = Reflect.call(getArea, integration, at);
            if (area == null) {
                return Answer.ALLOW; // wilderness: Lands has no say
            }
            Object f = flags.getField(flag).get(null);
            if (f == null) {
                throw new IllegalStateException("Lands flag " + flag + " isn't set up yet");
            }
            return Boolean.TRUE.equals(Reflect.call(hasRoleFlag, area, owner, f)) ? Answer.ALLOW : Answer.DENY;
        }, Answer.UNKNOWN);
    }

    @Override
    public Answer pvp(UUID owner, Location at) {
        return roleFlag(owner, at, "ATTACK_PLAYER");
    }

    @Override
    public Answer harmAnimal(UUID owner, LivingEntity animal) {
        return roleFlag(owner, animal.getLocation(), "ATTACK_ANIMAL");
    }

    /** A gun explosion of this player may break the block if they may break blocks there ({@code Flags.BLOCK_BREAK}). */
    @Override
    public Answer build(UUID player, Location at) {
        try {
            flags.getField("BLOCK_BREAK");
        } catch (NoSuchFieldException | RuntimeException e) {
            return Answer.UNKNOWN; // an older Lands: nothing is broken in its lands
        }
        return roleFlag(player, at, "BLOCK_BREAK");
    }

    @Override
    public boolean hasTowns() {
        return true;
    }

    @Override
    public Relation relation(UUID owner, UUID other) {
        return ask(() -> {
            Object player = Reflect.call(getLandPlayer, integration, other);
            if (player == null) {
                return Relation.NONE; // only players who are online here are known
            }
            Collection<?> lands = (Collection<?>) Reflect.call(getLands, player);
            if (lands == null) {
                return Relation.NONE;
            }
            for (Object l : lands) {
                if (Boolean.TRUE.equals(Reflect.call(isTrusted, l, owner))) {
                    return Relation.SAME_TOWN;
                }
            }
            for (Object l : lands) {
                Object n = Reflect.call(getNation, l);
                if (n == null) {
                    continue;
                }
                Collection<?> members = (Collection<?>) Reflect.call(nationLands, n);
                if (members == null) {
                    continue;
                }
                for (Object nl : members) {
                    if (Boolean.TRUE.equals(Reflect.call(isTrusted, nl, owner))) {
                        return Relation.SAME_NATION;
                    }
                }
            }
            return Relation.NONE;
        }, Relation.NONE);
    }
}
