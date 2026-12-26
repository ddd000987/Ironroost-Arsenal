package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.WeaponRegistry;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Lets the turrets of one owner share out their targets: one that others already deal with comes last, so with enough
 * targets each turret has its own, and with few they shoot together. A target counts as dealt with once the others can
 * kill it within {@link #SECONDS}; until then more turrets may join in. What is close is shot by everyone. Turrets that
 * freeze share out among themselves only, as they hardly do damage. Main thread only.
 */
public final class Teamwork {

    /** A turret's own choice in its saved data: {@code on} or {@code off}; without one the settings decide. */
    public static final String KEY = "split-targets";

    /** Everyone shoots what is nearer than this (blocks). */
    static final double CLOSE = 8;
    static final int SECONDS = 10;

    /** One turret shooting at a target. */
    private record Claim(UUID turret, UUID owner, TurretType type, boolean freezes, double perSecond) {
    }

    /** Smaller groups first: 0 close, 1 needs somebody, 2 dealt with. */
    private record Rank(int group, int others, boolean held) {
        static final Comparator<Rank> ORDER = Comparator.comparingInt(Rank::group)
                .thenComparingInt(r -> r.group < 2 ? 0 : r.others)
                .thenComparing(r -> r.group == 2 && !r.held);
    }

    /** How one scan of one turret sees its candidates. */
    public record View(Comparator<LivingEntity> order, Predicate<LivingEntity> taken) {
        static final View ALONE = new View(null, e -> false);
    }

    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final WeaponRegistry weapons;
    private final RuntimeTable runtimes;
    private final CombatHooks hooks;
    private final Map<UUID, List<Claim>> claims = new HashMap<>();
    private final Map<UUID, List<UUID>> targetsOf = new HashMap<>();
    private long countedAt = Long.MIN_VALUE;

    Teamwork(TurretRegistry turrets, TypeRegistry types, WeaponRegistry weapons, RuntimeTable runtimes, CombatHooks hooks) {
        this.turrets = turrets;
        this.types = types;
        this.weapons = weapons;
        this.runtimes = runtimes;
        this.hooks = hooks;
    }

    /** Whether this turret leaves alone what others deal with. */
    public static boolean on(Turret t, TurretType type) {
        String own = t.data().get(KEY);
        return own == null ? type.targeting().splitTargets() : own.equals("on");
    }

    public static void set(Turret t, boolean on) {
        t.data().put(KEY, on ? "on" : "off");
    }

    static double health(LivingEntity e) {
        return e.getHealth() + Math.max(0, e.getAbsorptionAmount());
    }

    /** For one scan of this turret; asks each candidate's state only once, so that its order holds still. */
    View view(Turret t, TurretType type, AttackBehavior attack, Location muzzle, List<LivingEntity> held, long now) {
        if (!on(t, type)) {
            return View.ALONE;
        }
        if (countedAt != now) {
            count();
            countedAt = now;
        }
        Map<LivingEntity, Rank> seen = new HashMap<>();
        java.util.function.Function<LivingEntity, Rank> rank =
                e -> seen.computeIfAbsent(e, x -> rank(t, attack, muzzle, held, x));
        return new View(Comparator.comparing(rank, Rank.ORDER), e -> rank.apply(e).group == 2);
    }

    private Rank rank(Turret t, AttackBehavior attack, Location muzzle, List<LivingEntity> held, LivingEntity e) {
        boolean mine = held.contains(e);
        if (TargetPolicy.distanceSquared(muzzle, e) <= CLOSE * CLOSE) {
            return new Rank(0, 0, mine);
        }
        int others = 0;
        double damage = 0;
        for (Claim c : claims.getOrDefault(e.getUniqueId(), List.of())) {
            if (!c.turret.equals(t.id()) && c.owner.equals(t.owner()) && c.freezes == attack.freezes()) {
                others++;
                damage += c.perSecond * SECONDS * hooks.damageScale.applyAsDouble(c.type, e);
            }
        }
        double health = health(e);
        boolean enough = others > 0 && (attack.freezes() || damage >= health) || attack.onTheWay(t, e) >= health;
        return new Rank(enough ? 2 : 1, others, mine);
    }

    /** This turret has just chosen its targets; those that choose after it in the same tick already see that. */
    void chose(Turret t, long now) {
        if (countedAt == now) {
            drop(t.id());
            add(t);
        }
    }

    private void count() {
        claims.clear();
        targetsOf.clear();
        for (Turret t : turrets.all()) {
            add(t);
        }
    }

    private void drop(UUID turret) {
        List<UUID> old = targetsOf.remove(turret);
        if (old != null) {
            for (UUID target : old) {
                List<Claim> list = claims.get(target);
                if (list != null) {
                    list.removeIf(c -> c.turret.equals(turret));
                }
            }
        }
    }

    private void add(Turret t) {
        UnitRuntime rt = runtimes.find(t.id());
        if (rt == null || rt.lock().isEmpty() || !t.running()) {
            return;
        }
        TurretType type = types.get(t.typeId());
        AttackBehavior attack = type == null ? null : weapons.behavior(type.attack(), AttackBehavior.class);
        if (attack == null || !attack.purpose().hurts()) {
            return;
        }
        Claim claim = new Claim(t.id(), t.owner(), type, attack.freezes(), attack.damagePerSecond(type.stats(t.level())));
        List<UUID> mine = new ArrayList<>();
        for (LivingEntity e : rt.lock().targets()) {
            claims.computeIfAbsent(e.getUniqueId(), id -> new ArrayList<>()).add(claim);
            mine.add(e.getUniqueId());
        }
        targetsOf.put(t.id(), mine);
    }
}
