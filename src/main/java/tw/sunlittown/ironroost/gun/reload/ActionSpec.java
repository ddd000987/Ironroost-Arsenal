package tw.sunlittown.ironroost.gun.reload;

/**
 * A gun's {@code action:} section.
 *
 * @param type       how the action works
 * @param openTicks  ticks to open it
 * @param closeTicks ticks to close it
 * @param frequency  for pump and lever: the action is worked after every {@code frequency} shots
 */
public record ActionSpec(ActionType type, int openTicks, int closeTicks, int frequency) {

    public static final ActionSpec NONE = new ActionSpec(ActionType.NONE, 0, 0, 1);

    public ActionSpec {
        if (type == null) {
            throw new IllegalArgumentException("type");
        }
        if (openTicks < 0 || closeTicks < 0) {
            throw new IllegalArgumentException("ticks can't be negative");
        }
        if (frequency < 1) {
            throw new IllegalArgumentException("frequency must be at least 1: " + frequency);
        }
    }
}
