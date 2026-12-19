package tw.sunlittown.ironroost.target;

/**
 * When a candidate is checked (plan section 5.2). Everything is checked again at each phase, because the target
 * may have moved, changed sides or walked into a protected area in between.
 */
public enum Phase {
    /** Picking targets. */
    SELECT,
    /** Just before a shot leaves the unit. */
    FIRE,
    /** Where a shot lands or a blast reaches (shells, splash). Line of sight from the unit no longer matters here. */
    IMPACT
}
