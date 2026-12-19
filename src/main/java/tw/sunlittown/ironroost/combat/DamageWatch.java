package tw.sunlittown.ironroost.combat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

/**
 * Ties the server's damage events back to the hit that asked for them (plan section 5.3). The plugin pushes a hit
 * before asking the server to deal damage and pops it afterwards; a listener that only reads (at the last priority)
 * reports each damage event it sees. Only an event for the exact target of the newest open hit counts, so damage the
 * hit causes to someone else (thorns on the attacker, a nested hit) is never mistaken for it. Main thread only.
 */
public final class DamageWatch {

    private static final class Pending {
        final UUID target;
        boolean seen;
        boolean cancelled;
        double finalDamage;

        Pending(UUID target) {
            this.target = target;
        }
    }

    private final Deque<Pending> open = new ArrayDeque<>();

    /** Starts watching for the damage event of a hit on this target. */
    public void begin(UUID target) {
        open.push(new Pending(target));
    }

    /**
     * A damage event the server finished deciding: called by the listener for every damage event. Only an event for
     * the target of the newest open hit is kept (the last one wins if the server sends several).
     */
    public void observe(UUID entity, boolean cancelled, double finalDamage) {
        Pending p = open.peek();
        if (p == null || !p.target.equals(entity)) {
            return;
        }
        p.seen = true;
        p.cancelled = cancelled;
        p.finalDamage = finalDamage;
    }

    /** True while a hit waits for its event (listeners may skip events then). */
    public boolean watching() {
        return !open.isEmpty();
    }

    /**
     * Stops watching the newest hit and says what became of it. {@code diedNow} is whether the target is dead after
     * the hit. Call it in a {@code finally}, so a hit that throws still closes its watch.
     */
    public DamageResult end(boolean diedNow) {
        Pending p = open.poll();
        if (p == null || !p.seen) {
            return DamageResult.UNKNOWN;
        }
        if (p.cancelled) {
            return DamageResult.CANCELLED;
        }
        return diedNow ? DamageResult.killed(p.finalDamage) : DamageResult.dealt(p.finalDamage);
    }
}
