package tw.sunlittown.ironroost.core;

import java.util.Objects;

/** What {@link UnitPort#applyChange} did. */
public record ChangeResult(Status status, UnitSnapshot snapshot, String reason) {

    public enum Status {
        /** Applied. {@code snapshot} is the unit after the change. */
        APPLIED,
        /** Nothing changed: the unit has moved on since the revision given. {@code snapshot} is the newest one; read it and decide again. */
        STALE,
        /** Nothing changed: the change isn't allowed ({@code reason} says why). {@code snapshot} is unchanged. */
        REJECTED,
        /** Nothing changed: the unit doesn't exist (any more). {@code snapshot} is null. */
        GONE
    }

    public ChangeResult {
        Objects.requireNonNull(status, "status");
        if (status != Status.GONE) {
            Objects.requireNonNull(snapshot, "snapshot");
        }
    }

    public static ChangeResult applied(UnitSnapshot s) { return new ChangeResult(Status.APPLIED, s, null); }
    public static ChangeResult stale(UnitSnapshot s) { return new ChangeResult(Status.STALE, s, "revision " + s.revision() + " is newer"); }
    public static ChangeResult rejected(UnitSnapshot s, String why) { return new ChangeResult(Status.REJECTED, s, why); }
    public static ChangeResult gone() { return new ChangeResult(Status.GONE, null, "no such unit"); }

    public boolean applied() {
        return status == Status.APPLIED;
    }
}
