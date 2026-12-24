package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Finds what a unit should shoot (plan section 5.2 steps 2 to 5): nearby candidates in range that pass the cheap
 * rules, sorted by the unit's priority, then the expensive rules (line of sight, protection plugins) one by one
 * until enough are found or the scan's budget is spent. When the budget runs out, the next scan carries on where
 * this one stopped, so a crowd of hidden candidates can't hide one that can be shot forever.
 */
public final class TargetFinder {

    private final WorldView world;
    private final TargetPolicy policy;
    private volatile int maxExpensiveChecks = 24;

    public TargetFinder(WorldView world, TargetPolicy policy) {
        this.world = world;
        this.policy = policy;
    }

    public TargetPolicy policy() {
        return policy;
    }

    /** How many candidates per scan may get the expensive checks; protects against mob farms. */
    public void setMaxExpensiveChecks(int n) {
        maxExpensiveChecks = Math.max(1, n);
    }

    public int maxExpensiveChecks() {
        return maxExpensiveChecks;
    }

    /**
     * Up to {@code max} targets, best first. {@code lock} may be null; when given, its cursor says where this scan
     * starts in the sorted candidates and is moved on when the budget runs out (back to the start otherwise).
     */
    public List<LivingEntity> select(Shooter shooter, Location muzzle, int max, LockState lock) {
        return select(shooter, muzzle, max, lock, e -> true, null);
    }

    /**
     * The same among the candidates {@code wanted} lets through, by the order {@code first} (null = none) before the
     * shooter's priority.
     */
    public List<LivingEntity> select(Shooter shooter, Location muzzle, int max, LockState lock, Predicate<LivingEntity> wanted,
                                     Comparator<LivingEntity> first) {
        double range = shooter.range();
        double rangeSq = range * range;
        List<TargetContext> ok = new ArrayList<>();
        for (LivingEntity e : world.nearby(muzzle, range)) {
            double d = TargetPolicy.distanceSquared(muzzle, e);
            if (d > rangeSq) {
                continue; // also another world (infinite distance)
            }
            TargetContext ctx = new TargetContext(shooter, e, Categorizer.of(e, shooter.targeting()), d, muzzle, muzzle,
                    Purpose.DAMAGE, Phase.SELECT);
            if (policy.cheap(ctx).allowed() && wanted.test(e)) {
                ok.add(ctx);
            }
        }
        Comparator<TargetContext> priority = order(shooter.priority());
        Comparator<TargetContext> order = first == null ? priority
                : Comparator.comparing(TargetContext::candidate, first).thenComparing(priority);
        ok.sort(order);
        int n = ok.size();
        int start = lock == null || lock.cursor() >= n ? 0 : lock.cursor();
        List<TargetContext> out = new ArrayList<>();
        int checks = 0, visited = 0, i = start;
        while (visited < n && out.size() < max && checks < maxExpensiveChecks) {
            TargetContext ctx = ok.get(i);
            checks++;
            if (policy.expensive(ctx).allowed()) {
                out.add(ctx);
            }
            i = (i + 1) % n;
            visited++;
        }
        if (lock != null) {
            // budget spent before every candidate was looked at: carry on from here next time
            lock.setCursor(out.size() < max && visited < n ? i : 0);
        }
        out.sort(order);
        return out.stream().map(TargetContext::candidate).toList();
    }

    /** Best first; ties go to the nearer one, then to the smaller id, so the choice doesn't flicker. */
    public static Comparator<TargetContext> order(Priority p) {
        Comparator<TargetContext> byDistance = Comparator.comparingDouble(TargetContext::distanceSquared);
        Comparator<TargetContext> byHealth = Comparator.comparingDouble(c -> c.candidate().getHealth());
        Comparator<TargetContext> main = switch (p) {
            case CLOSEST -> byDistance;
            case FARTHEST -> byDistance.reversed();
            case LOWEST_HEALTH -> byHealth.thenComparing(byDistance);
            case HIGHEST_HEALTH -> byHealth.reversed().thenComparing(byDistance);
        };
        return main.thenComparing(c -> c.candidate().getUniqueId(), Comparator.nullsLast(Comparator.naturalOrder()));
    }
}
