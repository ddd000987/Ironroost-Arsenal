package tw.sunlittown.turrets.platform;

import tw.sunlittown.ironroost.hooks.RetryGate;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import tw.sunlittown.turrets.model.BlockPos;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Talks to Towny without linking against it: every call goes through reflection, so the plugin loads and
 * runs the same whether Towny is installed or not. If Towny's API doesn't match at start (a newer or older
 * Towny), the bridge logs once and the town rules do nothing. If a call fails later, the bridge reports
 * {@link #failing()} for a minute and then tries again; meanwhile turrets can't be placed under the town
 * rules and don't target players (see RuleBook).
 *
 * <p>Uses these public Towny methods: TownyAPI.getInstance(), getTown(Location), getResident(UUID),
 * getTownBlock(Location); Resident.getTownOrNull(), getUUID(); TownBlock.getResidentOrNull();
 * Town.getUUID(); CombatUtil.isSameNation(Town, Town), CombatUtil.isAlly(Town, Town); TownyAPI.isPVP(Location)
 * (optional: without it, town PvP settings aren't checked).
 */
public final class TownyBridge implements TownBridge {

    /** How long to wait after a failed call before trying Towny again. */
    static final long RETRY_MILLIS = 60_000;

    private final Logger logger;
    private final RetryGate gate = new RetryGate(System::currentTimeMillis, RETRY_MILLIS);
    private Object api;
    private Method getTownAt, getResident, getTownBlock, residentTown, residentUuid, plotResident, townUuid,
            sameNation, ally, isPvp, cachePermission;
    private Object destroy;

    private TownyBridge(Logger logger) {
        this.logger = logger;
    }

    /** The bridge for the installed Towny, or {@link TownBridge#NONE} if Towny isn't there or doesn't fit. */
    public static TownBridge find(Logger logger) {
        Plugin towny;
        try {
            towny = Bukkit.getPluginManager().getPlugin("Towny");
        } catch (RuntimeException e) {
            return NONE; // no server (tests) or no plugin manager yet
        }
        if (towny == null || !towny.isEnabled()) {
            return NONE;
        }
        TownyBridge b = new TownyBridge(logger);
        try {
            ClassLoader cl = towny.getClass().getClassLoader();
            Class<?> apiClass = Class.forName("com.palmergames.bukkit.towny.TownyAPI", true, cl);
            Class<?> town = Class.forName("com.palmergames.bukkit.towny.object.Town", true, cl);
            Class<?> resident = Class.forName("com.palmergames.bukkit.towny.object.Resident", true, cl);
            Class<?> townBlock = Class.forName("com.palmergames.bukkit.towny.object.TownBlock", true, cl);
            Class<?> combat = Class.forName("com.palmergames.bukkit.towny.utils.CombatUtil", true, cl);
            b.api = apiClass.getMethod("getInstance").invoke(null);
            b.getTownAt = apiClass.getMethod("getTown", Location.class);
            b.getResident = apiClass.getMethod("getResident", UUID.class);
            b.getTownBlock = apiClass.getMethod("getTownBlock", Location.class);
            b.residentTown = resident.getMethod("getTownOrNull");
            b.residentUuid = resident.getMethod("getUUID");
            b.plotResident = townBlock.getMethod("getResidentOrNull");
            b.townUuid = town.getMethod("getUUID");
            b.sameNation = combat.getMethod("isSameNation", town, town);
            b.ally = combat.getMethod("isAlly", town, town);
            try {
                b.isPvp = apiClass.getMethod("isPVP", Location.class);
            } catch (NoSuchMethodException e) {
                logger.info("This Towny has no TownyAPI.isPVP; town PvP settings aren't checked.");
            }
            try {
                Class<?> cache = Class.forName("com.palmergames.bukkit.towny.utils.PlayerCacheUtil", true, cl);
                Class<?> action = Class.forName("com.palmergames.bukkit.towny.object.TownyPermission$ActionType", true, cl);
                b.cachePermission = cache.getMethod("getCachePermission", org.bukkit.entity.Player.class, Location.class,
                        org.bukkit.Material.class, action);
                for (Object c : action.getEnumConstants()) {
                    if (((Enum<?>) c).name().equals("DESTROY")) {
                        b.destroy = c;
                    }
                }
                if (b.destroy == null) {
                    throw new NoSuchFieldException("TownyPermission.ActionType.DESTROY");
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                b.cachePermission = null;
                logger.info("This Towny has no PlayerCacheUtil.getCachePermission; gun explosions won't break blocks: " + e);
            }
            logger.info("Found Towny; town rules are on.");
            return b;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.warning("Found Towny, but its version doesn't match; town rules are off: " + e);
            return NONE;
        }
    }

    @Override
    public boolean active() {
        return true;
    }

    @Override
    public boolean failing() {
        return gate.closed();
    }

    private Location location(BlockPos pos) {
        World w = Bukkit.getWorld(pos.world());
        return w == null ? null : new Location(w, pos.x() + 0.5, pos.y(), pos.z() + 0.5);
    }

    private Object call(Method m, Object target, Object... args) {
        if (gate.closed()) {
            return null;
        }
        try {
            Object out = m.invoke(target, args);
            if (gate.succeeded()) {
                logger.info("Towny works again; town rules are back on.");
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (gate.failed()) {
                logger.warning("Calling Towny failed; until it works again turrets can't be placed under the "
                        + "town rules and don't target players. Trying again every " + RETRY_MILLIS / 1000
                        + " seconds: " + e);
            }
            return null;
        }
    }

    private Object town(UUID player) {
        Object res = call(getResident, api, player);
        return res == null ? null : call(residentTown, res);
    }

    /** Towny's own build-permission check ({@code PlayerCacheUtil.getCachePermission(…, DESTROY)}) for the online player. */
    @Override
    public Boolean canDestroy(UUID player, Location at) {
        if (at == null || at.getWorld() == null) {
            return true;
        }
        if (cachePermission == null || gate.closed()) {
            return null;
        }
        org.bukkit.entity.Player p;
        try {
            p = Bukkit.getPlayer(player);
        } catch (RuntimeException e) {
            p = null;
        }
        if (p == null) {
            return null;
        }
        Object ok = call(cachePermission, null, p, at, at.getBlock().getType(), destroy);
        return ok == null ? null : Boolean.TRUE.equals(ok);
    }

    @Override
    public String townAt(BlockPos pos) {
        Location l = location(pos);
        Object t = l == null ? null : call(getTownAt, api, l);
        Object id = t == null ? null : call(townUuid, t);
        return id == null ? null : id.toString();
    }

    @Override
    public String townOf(UUID player) {
        Object t = town(player);
        Object id = t == null ? null : call(townUuid, t);
        return id == null ? null : id.toString();
    }

    @Override
    public UUID plotOwner(BlockPos pos) {
        Location l = location(pos);
        Object tb = l == null ? null : call(getTownBlock, api, l);
        Object res = tb == null ? null : call(plotResident, tb);
        Object id = res == null ? null : call(residentUuid, res);
        return id instanceof UUID u ? u : null;
    }

    @Override
    public boolean pvpOff(BlockPos pos) {
        if (isPvp == null) {
            return false;
        }
        Location l = location(pos);
        if (l == null) {
            return false;
        }
        Object pvp = call(isPvp, api, l);
        return pvp == null ? failing() : Boolean.FALSE.equals(pvp);
    }

    @Override
    public Relation relation(UUID a, UUID b) {
        Object ta = town(a);
        Object tb = ta == null ? null : town(b);
        if (ta == null || tb == null) {
            return Relation.NONE;
        }
        Object ia = call(townUuid, ta);
        if (ia != null && ia.equals(call(townUuid, tb))) {
            return Relation.SAME_TOWN;
        }
        if (Boolean.TRUE.equals(call(sameNation, null, ta, tb))) {
            return Relation.SAME_NATION;
        }
        if (Boolean.TRUE.equals(call(ally, null, ta, tb))) {
            return Relation.ALLY;
        }
        return Relation.NONE;
    }
}
