package tw.sunlittown.turrets.combat;

import org.bukkit.entity.LivingEntity;

/** Hits each target at once (no flying projectile). Each shot can miss according to {@code accuracy}. */
public final class BurstAttack implements AttackBehavior {

    public static final String ID = "burst";

    @Override
    public String id() {
        return ID;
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
            if (hit) {
                ctx.hit(target, ctx.stats().damage());
                hits++;
            } else {
                ctx.miss(target);
            }
        }
        return hits;
    }
}
