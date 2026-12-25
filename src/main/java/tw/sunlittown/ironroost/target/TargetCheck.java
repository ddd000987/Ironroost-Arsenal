package tw.sunlittown.ironroost.target;

/**
 * A check of one candidate at one phase: allowed, hidden only by a wall, or refused. {@code passing}: what keeps
 * it from being acted on is only where it and the unit are, and passes when they move.
 */
public record TargetCheck(TargetPolicy.Verdict verdict, boolean hidden, boolean passing) {

    public TargetCheck(TargetPolicy.Verdict verdict, boolean hidden) {
        this(verdict, hidden, hidden);
    }

    /** The answer of the shared rules; a target refused only for the line of sight is hidden. */
    public static TargetCheck of(TargetPolicy.Verdict verdict) {
        return new TargetCheck(verdict, !verdict.allowed() && "line-of-sight".equals(verdict.reason()));
    }

    public static TargetCheck refuse(String reason) {
        return new TargetCheck(TargetPolicy.Verdict.refuse(reason), false);
    }
}
