package tw.sunlittown.ironroost.target;

import org.bukkit.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What one unit is aiming at between scans (plan section 5.2 steps 4 and 7). Kept in memory only, main thread only.
 * The entities are only held while the unit is loaded; a new generation of the unit starts with an empty lock.
 */
public final class LockState {

    /** How long a locked target may be hidden behind a wall before the lock is given up. */
    public static final int HIDDEN_TOLERANCE_TICKS = 20;

    private final List<LivingEntity> targets = new ArrayList<>();
    private final Map<UUID, Long> hiddenSince = new HashMap<>();
    private LivingEntity manual;
    private boolean byHand;
    private long lockedAt = Long.MIN_VALUE;
    private int cursor;

    /** The targets, best first (empty when the unit has none). */
    public List<LivingEntity> targets() {
        return List.copyOf(targets);
    }

    public boolean isEmpty() {
        return targets.isEmpty();
    }

    /** The best target, or null; unlike {@link #targets()} it makes no copy. */
    public LivingEntity first() {
        return targets.isEmpty() ? null : targets.getFirst();
    }

    /** True if this entity is one of the targets. */
    public boolean holds(LivingEntity e) {
        return targets.contains(e);
    }

    /** Locks onto new targets, found by a scan at this tick. */
    public void lock(List<LivingEntity> found, long tick) {
        targets.clear();
        targets.addAll(found);
        hiddenSince.keySet().retainAll(found.stream().map(LivingEntity::getUniqueId).toList());
        lockedAt = tick;
    }

    /**
     * What an automatic scan leaves locked. {@code held} are the targets still locked (best first), {@code waiting}
     * those of them that are only hidden for a moment ({@link #hidden}), {@code found} what the scan picked. A unit
     * that keeps its target keeps them all and fills the free places; any other takes what the scan picked, with the
     * hidden ones behind it while there is room (the held ones when the scan found nothing). The caller must not act on
     * the waiting ones.
     */
    public static List<LivingEntity> relock(List<LivingEntity> held, Collection<LivingEntity> waiting,
                                            List<LivingEntity> found, boolean keepTarget, int max) {
        boolean keep = found.isEmpty() || keepTarget && !held.isEmpty();
        if (!keep && waiting.isEmpty()) {
            return List.copyOf(found);
        }
        LinkedHashSet<LivingEntity> locked = new LinkedHashSet<>();
        if (keep) {
            locked.addAll(held);
        }
        locked.addAll(found);
        locked.addAll(waiting);
        return locked.stream().limit(Math.max(1, max)).toList();
    }

    /** Makes the next action scan again instead of reusing these targets (they stay as a fallback). */
    public void markStale() {
        if (manual == null) {
            lockedAt = Long.MIN_VALUE;
        }
    }

    /** The tick of the last scan that set this lock, or {@link Long#MIN_VALUE} if never. */
    public long lockedAt() {
        return lockedAt;
    }

    /** Drops one target (it died, left, became a friend…). */
    public void drop(LivingEntity e) {
        targets.remove(e);
        hiddenSince.remove(e.getUniqueId());
        if (manual == e) {
            manual = null;
        }
    }

    /** Drops everything, the manual target included, and goes back to choosing targets automatically. */
    public void clear() {
        targets.clear();
        hiddenSince.clear();
        manual = null;
        byHand = false;
        lockedAt = Long.MIN_VALUE;
    }

    /**
     * Notes that a locked target can't be seen at this tick. Returns true while it may stay locked (hidden for at most
     * {@link #HIDDEN_TOLERANCE_TICKS}), false once it should be dropped.
     */
    public boolean hidden(LivingEntity e, long tick) {
        long since = hiddenSince.computeIfAbsent(e.getUniqueId(), k -> tick);
        return tick - since <= HIDDEN_TOLERANCE_TICKS;
    }

    /** Notes that a locked target can be seen again. */
    public void seen(LivingEntity e) {
        hiddenSince.remove(e.getUniqueId());
    }

    /** A target chosen by hand (drones' controllers, the API), or null for automatic. */
    public LivingEntity manual() {
        return manual;
    }

    /**
     * Aims by hand at this target. The unit then shoots nothing else until {@link #clear()}, also after the target
     * is dropped (it waits for a new one picked by hand).
     */
    public void setManual(LivingEntity target, long tick) {
        clear();
        manual = target;
        byHand = target != null;
        if (target != null) {
            targets.add(target);
            lockedAt = tick;
        }
    }

    /** True while the unit only shoots targets picked by hand. */
    public boolean byHand() {
        return byHand;
    }

    /** Where the next scan continues when the last one ran out of its budget (plan 5.2 step 5). */
    public int cursor() {
        return cursor;
    }

    public void setCursor(int cursor) {
        this.cursor = Math.max(0, cursor);
    }
}
