package tw.sunlittown.turrets.combat;

/**
 * A rule that can stop a turret from shooting a candidate. Filters run in {@link #order()} (low first);
 * the first one that says no wins. Later features (peacekeeping, trusted list, towns…) add their own
 * filter to {@link FilterChain} instead of changing the attack code.
 */
public interface TargetFilter {

    String id();

    /** Lower runs first. Built-in: 0 valid, 10 category, 20 owner, 30 game mode, 40 bypass, 50 invisible, 60 named, 1000 line of sight. */
    int order();

    /** True for slow checks (like line of sight): they run only on the best candidates, after sorting. */
    default boolean expensive() {
        return false;
    }

    boolean allows(TargetContext ctx);
}
