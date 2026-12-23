package tw.sunlittown.turrets.combat;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.combat.Hitscan;
import tw.sunlittown.ironroost.core.UnitKind;

import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * Hits each target at once (no flying projectile). Each shot can miss according to {@code accuracy}. The burst
 * turret's weapon uses it, and so does the machine-gun drone: both fire through the one {@link Hitscan} algorithm.
 */
public final class BurstAttack implements AttackBehavior {

    public static final String ID = Hitscan.ID;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Set<UnitKind> kinds() {
        return Set.of(UnitKind.TURRET, UnitKind.DRONE);
    }

    @Override
    public int fire(FireContext ctx) {
        return Hitscan.fire(new Hitscan.Shot() {
            public List<LivingEntity> targets() { return ctx.targets(); }
            public double accuracy() { return ctx.stats().accuracy(); }
            public RandomGenerator random() { return ctx.random(); }
            public double rollDamage() { return ctx.stats().rollDamage(ctx.random()); }
            public void shootEffect() { ctx.effects().shoot(ctx.type(), ctx.barrelEnd()); }
            public void beam(LivingEntity target, boolean hit) { ctx.effects().beam(ctx.type(), ctx.barrelEnd(), target, hit); }
            public void fired() { ctx.fired(); }
            public DamageResult strike(LivingEntity target, double damage) { return ctx.strike(target, damage, ctx.muzzle()); }
            public void miss(LivingEntity target) { ctx.miss(target); }
        });
    }
}
