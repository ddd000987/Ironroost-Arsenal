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

    /** Scans in a row that found nothing (for backing off). */
    public int emptyScans() { return emptyScans; }
    public void foundSomething() { emptyScans = 0; }
    public void foundNothing() { emptyScans++; }
}
