package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.model.Priority;
import tw.sunlittown.turrets.model.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Finds what a turret should shoot right now. */
public final class TargetSelector {

    private final WorldBridge worlds;
    private final FilterChain chain;

    public TargetSelector(WorldBridge worlds, FilterChain chain) {
        this.worlds = worlds;
        this.chain = chain;
    }

    /** The point on an entity turrets aim at: the middle of its body. */
    public static Location aimPoint(LivingEntity e) {
        return e.getLocation().clone().add(0, e.getHeight() * 0.5, 0);
    }

    public List<LivingEntity> select(Turret turret, TurretType type, LevelStats stats, Location muzzle) {
        return select(turret, type, stats, muzzle, stats.maxTargets());
    }

    /**
     * True if the turret's settings and rules allow shooting this entity at all (its group is switched on,
     * it isn't the owner, a friend, invisible…), whatever its distance and walls. Used for splash damage.
     */
    public boolean allowed(Turret turret, TurretType type, LevelStats stats, LivingEntity e, Location from) {
        TargetCategory category = Categorizer.of(e, type.targeting());
        Location aim = aimPoint(e);
        double d = aim.getWorld() == null || from.getWorld() == null || aim.getWorld().equals(from.getWorld())
                ? aim.distanceSquared(from) : Double.MAX_VALUE;
        return chain.cheapRejection(new TargetContext(turret, type, stats, e, category, d, from)) == null;
    }

    /** True if none of the cheap filters with these ids refuses this entity. */
    public boolean allowedBy(Turret turret, TurretType type, LevelStats stats, LivingEntity e, Location from,
                             java.util.Collection<String> filterIds) {
        TargetCategory category = Categorizer.of(e, type.targeting());
        Location aim = aimPoint(e);
        double d = aim.getWorld() == null || from.getWorld() == null || aim.getWorld().equals(from.getWorld())
                ? aim.distanceSquared(from) : Double.MAX_VALUE;
        return chain.cheapRejectionAmong(new TargetContext(turret, type, stats, e, category, d, from), filterIds) == null;
    }

    private volatile int maxExpensiveChecks = 24;

    /** How many candidates per scan may get the expensive checks (line of sight); protects against mob farms. */
    public void setMaxExpensiveChecks(int n) {
        maxExpensiveChecks = Math.max(1, n);
    }

    /** Up to {@code max} targets, best first. */
    public List<LivingEntity> select(Turret turret, TurretType type, LevelStats stats, Location muzzle, int max) {
        double rangeSq = stats.range() * stats.range();
        List<TargetContext> ok = new ArrayList<>();
        for (LivingEntity e : worlds.nearby(muzzle, stats.range())) {
            Location aim = aimPoint(e);
            if (aim.getWorld() != null && muzzle.getWorld() != null && !aim.getWorld().equals(muzzle.getWorld())) {
                continue;
            }
            double d = aim.distanceSquared(muzzle);
            if (d > rangeSq) {
                continue;
            }
            TargetCategory category = Categorizer.of(e, type.targeting());
            TargetContext ctx = new TargetContext(turret, type, stats, e, category, d, muzzle);
            if (chain.cheapRejection(ctx) == null) {
                ok.add(ctx);
            }
        }
        ok.sort(order(turret.settings().priority()));
        List<LivingEntity> out = new ArrayList<>();
        int checks = 0;
        for (TargetContext ctx : ok) {
            if (out.size() >= max || checks >= maxExpensiveChecks) {
                break;
            }
            checks++;
            if (chain.expensiveRejection(ctx) == null) {
                out.add(ctx.candidate());
            }
        }
        return out;
    }

    static Comparator<TargetContext> order(Priority p) {
        Comparator<TargetContext> byDistance = Comparator.comparingDouble(TargetContext::distanceSquared);
        Comparator<TargetContext> byHealth = Comparator.comparingDouble(c -> c.candidate().getHealth());
        return switch (p) {
            case CLOSEST -> byDistance;
            case FARTHEST -> byDistance.reversed();
            case LOWEST_HEALTH -> byHealth.thenComparing(byDistance);
            case HIGHEST_HEALTH -> byHealth.reversed().thenComparing(byDistance);
        };
    }
}
