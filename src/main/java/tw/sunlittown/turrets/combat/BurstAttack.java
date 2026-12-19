package tw.sunlittown.turrets.combat;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.core.UnitKind;

import java.util.Set;

/**
 * Hits each target at once (no flying projectile). Each shot can miss according to {@code accuracy}. The burst
 * turret's weapon uses it, and so will the machine-gun drone (M07), so drones may carry it too.
 */
public final class BurstAttack implements AttackBehavior {

    public static final String ID = "hitscan";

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
        if (ctx.targets().isEmpty()) {
            return 0;
        }
        ctx.effects().shoot(ctx.type(), ctx.muzzle());
        int hits = 0;
        for (LivingEntity target : ctx.targets()) {
            boolean hit = ctx.stats().accuracy() >= 1.0 || ctx.random().nextDouble() < ctx.stats().accuracy();
            ctx.effects().beam(ctx.type(), ctx.muzzle(), target, hit);
            ctx.fired(); // a shot that misses was still fired
            if (hit) {
                if (ctx.strike(target, ctx.stats().rollDamage(ctx.random()), ctx.muzzle()).effective()) {
                    hits++; // a hit another plugin cancelled doesn't count
                }
            } else {
                ctx.miss(target);
            }
        }
        return hits;
    }
}
