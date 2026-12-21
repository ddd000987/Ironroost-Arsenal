package tw.sunlittown.ironroost.gun.reload;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

/**
 * A reload, or the working of an action after a shot, under way on one gun (WeaponMechanics' {@code ChainTask} chain,
 * MIT, see NOTICE). Kept in memory only: nothing it holds is owed to anyone, since rounds are only counted once a load
 * step has taken its items, so dropping a job (the player switched slots, left, died) loses nothing.
 */
public final class ReloadJob {

    /** What the job is. */
    public enum Kind {
        /** A reload: open, load, close as the action needs. */
        RELOAD,
        /** Working the action (after a shot, or closing an action left open). */
        CYCLE
    }

    private final UUID gunId;
    private final Kind kind;
    private final boolean stepwise;
    private final Deque<ReloadPhase> left;
    private String ammoId;
    private ReloadPhase current;
    private long phaseEnds;
    private int loaded;

    /**
     * @param ammoId   the ammo kind being loaded ("" for money or no ammo)
     * @param stepwise true if a load step loads only a few rounds and shooting may stop it
     */
    public ReloadJob(UUID gunId, Kind kind, Collection<ReloadPhase> phases, String ammoId, boolean stepwise) {
        if (phases.isEmpty()) {
            throw new IllegalArgumentException("a job needs at least one step");
        }
        this.gunId = gunId;
        this.kind = kind;
        this.stepwise = stepwise;
        this.left = new ArrayDeque<>(phases);
        this.ammoId = ammoId == null ? "" : ammoId;
    }

    public UUID gunId() { return gunId; }
    public Kind kind() { return kind; }
    public boolean stepwise() { return stepwise; }
    public String ammoId() { return ammoId; }
    public void setAmmoId(String id) { this.ammoId = id == null ? "" : id; }
    public ReloadPhase current() { return current; }
    public long phaseEnds() { return phaseEnds; }
    /** Rounds this job has put in so far. */
    public int loaded() { return loaded; }
    public void addLoaded(int rounds) { loaded += rounds; }

    /** Starts the next step, ending at {@code endsAt}; returns it, or null when there are no steps left. */
    public ReloadPhase next(long now, ActionSpec action, int loadTicks) {
        current = left.pollFirst();
        if (current != null) {
            phaseEnds = now + ReloadPlan.ticks(current, action, loadTicks);
        }
        return current;
    }

    /** Another load step after the one just finished (a gun that loads a few rounds at a time). */
    public void loadAgain() {
        left.addFirst(ReloadPhase.LOAD);
    }

    /** No more load steps: what is left is only working the action. */
    public void stopLoading() {
        left.removeIf(p -> p == ReloadPhase.LOAD);
    }

    /** True if a step that closes the action is still to come. */
    public boolean closes() {
        return current == ReloadPhase.CLOSE || left.contains(ReloadPhase.CLOSE);
    }

    /** The steps still to come after the current one (tests). */
    public List<ReloadPhase> left() {
        return List.copyOf(left);
    }
}
