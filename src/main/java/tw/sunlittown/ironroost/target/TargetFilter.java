package tw.sunlittown.ironroost.target;

/**
 * A rule that can stop a unit from shooting a candidate. Filters run in {@link #order()} (low first); the first one
 * that says no wins. Features add their own filter to {@link FilterChain} instead of changing the attack code.
 */
public interface TargetFilter {

    String id();

    /**
     * Lower runs first. Built-in: 0 valid, 10 category, 20 owner, 30 game mode, 40 bypass, 50 invisible, 60 named,
     * 70 trusted, 72 no-pvp, 74 regions, 75 relations, 76 claimed animals, 80 rules of other plugins, 1000 line of sight.
     */
    int order();

    /**
     * True for slow checks (line of sight, protection plugins): they run only on the best candidates, after sorting,
     * within the scan's budget.
     */
    default boolean expensive() {
        return false;
    }

    /**
     * True for rules that keep someone safe (a no-PvP area, a protection plugin, game mode, another plugin's rule…). A wide
     * splash or a manual target may relax the owner's choices of what to shoot, never one of these.
     */
    default boolean safety() {
        return false;
    }

    /** True if this rule is asked for this purpose. By default only for hurting someone. */
    default boolean appliesTo(Purpose purpose) {
        return purpose.hurts();
    }

    /** True if this rule is asked at this phase. By default at every phase. */
    default boolean appliesAt(Phase phase) {
        return true;
    }

    boolean allows(TargetContext ctx);
}
