package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.FilterChain;
import tw.sunlittown.ironroost.target.LockState;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetFinder;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.target.WorldView;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Collection;
import java.util.List;

/** Finds what a turret should shoot: the turret side of the shared {@link TargetFinder} and {@link TargetPolicy}. */
public final class TargetSelector {

    private final TargetPolicy policy;
    private final TargetFinder finder;

    public TargetSelector(WorldBridge worlds, FilterChain chain) {
        this(view(worlds), new TargetPolicy(chain));
    }

    public TargetSelector(WorldView world, TargetPolicy policy) {
        this.policy = policy;
        this.finder = new TargetFinder(world, policy);
    }

    /** The world access targeting needs, from a turret world bridge. */
    public static WorldView view(WorldBridge worlds) {
        return new WorldView() {
            public Collection<LivingEntity> nearby(Location centre, double radius) { return worlds.nearby(centre, radius); }
            public boolean clearLine(Location from, LivingEntity target) { return worlds.clearLine(from, target); }
        };
    }

    public TargetPolicy policy() {
        return policy;
    }

    public TargetFinder finder() {
        return finder;
    }

    /** The point on an entity turrets aim at: the middle of its body. */
    public static Location aimPoint(LivingEntity e) {
        return Aim.point(e);
    }

    public List<LivingEntity> select(Turret turret, TurretType type, LevelStats stats, Location muzzle) {
        return select(turret, type, stats, muzzle, stats.maxTargets());
    }

    /** Up to {@code max} targets, best first. */
    public List<LivingEntity> select(Turret turret, TurretType type, LevelStats stats, Location muzzle, int max) {
        return finder.select(new TurretShooter(turret, type, stats), muzzle, max, null);
    }

    /** Like {@link #select(Turret, TurretType, LevelStats, Location, int)}, carrying on from the lock's cursor. */
    public List<LivingEntity> select(Turret turret, TurretType type, LevelStats stats, Location muzzle, int max, LockState lock) {
        return select(turret, type, stats, muzzle, max, lock, null);
    }

    /** The same, by the order {@code first} (null = none) before the turret's own priority. */
    public List<LivingEntity> select(Turret turret, TurretType type, LevelStats stats, Location muzzle, int max, LockState lock,
                                     java.util.Comparator<LivingEntity> first) {
        return finder.select(new TurretShooter(turret, type, stats), muzzle, max, lock, e -> true, first);
    }

    /** How many candidates per scan may get the expensive checks (line of sight); protects against mob farms. */
    public void setMaxExpensiveChecks(int n) {
        finder.setMaxExpensiveChecks(n);
    }

    /**
     * True if every rule (cheap and expensive, apart from line of sight) allows the turret to hurt this entity where
     * a shot landed. Used for splash damage.
     */
    public boolean allowed(Turret turret, TurretType type, LevelStats stats, LivingEntity e, Location at, Location muzzle) {
        return policy.evaluate(TargetPolicy.context(new TurretShooter(turret, type, stats), e, at, muzzle,
                Purpose.DAMAGE, Phase.IMPACT)).allowed();
    }

    /** True if no safety rule (a no-PvP area, a protection plugin, game mode, another plugin's rule…) refuses this entity there. */
    public boolean safe(Turret turret, TurretType type, LevelStats stats, LivingEntity e, Location at, Location muzzle) {
        return policy.evaluate(TargetPolicy.context(new TurretShooter(turret, type, stats), e, at, muzzle,
                Purpose.DAMAGE, Phase.IMPACT), TargetPolicy.Scope.SAFETY_ONLY).allowed();
    }
}
