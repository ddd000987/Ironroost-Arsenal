package tw.sunlittown.ironroost.combat;

import tw.sunlittown.ironroost.target.LockState;

import java.util.UUID;

/**
 * One unit's state in the world that is never saved (plan section 3.2 {@code UnitRuntime}): when it next looks for
 * targets and next acts, on the plugin's one clock, and what it is aiming at. A new generation starts whenever the
 * unit is removed, unloaded or swapped, so anything still in flight from the old one (a shell, a delayed effect)
 * can tell that its source is gone. Main thread only.
 */
public final class UnitRuntime {

    private final UUID unitId;
    private final long generation;
    private final LockState lock = new LockState();
    private long nextScan;
    private long nextAction;
    private int emptyScans;
    private boolean aiming;
    private long steadyUntil = Long.MIN_VALUE;

    public UnitRuntime(UUID unitId, long generation, long nextScan, long nextAction) {
        this.unitId = unitId;
        this.generation = generation;
        this.nextScan = nextScan;
        this.nextAction = nextAction;
    }

    public UUID unitId() { return unitId; }
    public long generation() { return generation; }
    public LockState lock() { return lock; }
    public long nextScan() { return nextScan; }
    public long nextAction() { return nextAction; }
    public void setNextScan(long tick) { nextScan = tick; }
    public void setNextAction(long tick) { nextAction = tick; }

    /** Its gun is still turning to its target: it holds its fire until {@link #aimed}. */
    public void aiming() { aiming = true; }

    /** Its gun points at its target. After a turn it stays with that target for {@code hold} ticks. */
    public void aimed(long now, int hold) {
        if (aiming) {
            aiming = false;
            steadyUntil = now + hold;
        }
    }

    /** True while it shouldn't change its target for a better one: it is turning to it, or has just done so. */
    public boolean steady(long now) { return aiming || now < steadyUntil; }

    /** It has nothing to aim at any more. */
    public void stopAiming() {
        aiming = false;
        steadyUntil = Long.MIN_VALUE;
    }

    /** Scans in a row that found nothing (for backing off). */
    public int emptyScans() { return emptyScans; }
    public void foundSomething() { emptyScans = 0; }
    public void foundNothing() { emptyScans++; }
}
