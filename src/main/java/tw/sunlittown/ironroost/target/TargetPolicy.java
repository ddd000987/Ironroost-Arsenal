package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

/**
 * The one place that decides whether a unit may act on a candidate (plan section 3.2 {@code TargetPolicy}):
 * picking targets, the check just before firing, manual targets and where shells land all ask here, so no weapon
 * keeps its own copy of the rules. Main thread only.
 */
public final class TargetPolicy {

    /** The answer: allowed, or the id of the rule that refused. */
    public record Verdict(boolean allowed, String reason) {
        public static final Verdict ALLOW = new Verdict(true, null);

        public static Verdict refuse(String reason) {
            return new Verdict(false, reason);
        }
    }

    /** How much of the rules a check uses. */
    public enum Scope {
        /** Every rule (the owner's choices and the safety rules). */
        ALL,
        /** Only the safety rules: for a splash that may hit anyone but the owner's friends. */
        SAFETY_ONLY
    }

    private final FilterChain chain;

    public TargetPolicy(FilterChain chain) {
        this.chain = chain;
    }

    public FilterChain chain() {
        return chain;
    }

    /** Builds the context for a candidate: its group, and its distance from {@code from} (infinite in another world). */
    public static TargetContext context(Shooter shooter, LivingEntity candidate, Location from, Location origin,
                                        Purpose purpose, Phase phase) {
        TargetCategory category = Categorizer.of(candidate, shooter.targeting());
        return new TargetContext(shooter, candidate, category, distanceSquared(from, candidate), from, origin, purpose, phase);
    }

    /** Squared distance from the point to the entity's aim point, or {@link Double#MAX_VALUE} in another world. */
    public static double distanceSquared(Location from, LivingEntity e) {
        Location aim = Aim.point(e);
        if (aim.getWorld() != null && from.getWorld() != null && !aim.getWorld().equals(from.getWorld())) {
            return Double.MAX_VALUE;
        }
        return aim.distanceSquared(from);
    }

    public Verdict evaluate(TargetContext ctx) {
        return evaluate(ctx, Scope.ALL);
    }

    public Verdict evaluate(TargetContext ctx, Scope scope) {
        String r = scope == Scope.ALL ? chain.rejection(ctx) : chain.safetyRejection(ctx);
        return r == null ? Verdict.ALLOW : Verdict.refuse(r);
    }

    /** Only the cheap rules (used while gathering candidates, before sorting). */
    public Verdict cheap(TargetContext ctx) {
        String r = chain.cheapRejection(ctx);
        return r == null ? Verdict.ALLOW : Verdict.refuse(r);
    }

    /** Only the expensive rules (line of sight, protection plugins), for candidates that passed the cheap ones. */
    public Verdict expensive(TargetContext ctx) {
        String r = chain.expensiveRejection(ctx);
        return r == null ? Verdict.ALLOW : Verdict.refuse(r);
    }
}
