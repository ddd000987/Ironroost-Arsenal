package tw.sunlittown.ironroost.ammo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The rounds one unit (turret or drone) holds, kept by where they came from: an ammo code for rounds put in as
 * items, {@link AmmoCatalog#FREE} for rounds nobody put in. The total is always the sum of the parts. This is the
 * only place a unit's rounds live, and only {@link AmmoLedger} changes it; everything else reads it.
 *
 * <p>Rounds of a code the catalog no longer has stay where they are: they are not fired, not given back and not
 * turned into another kind, until the kind is back.
 */
public final class AmmoAccount {

    /** One source and its rounds. Only {@link AmmoCatalog#FREE} can't be taken out as items. */
    public record Entry(String source, long rounds, boolean withdrawable) {
        public Entry {
            Objects.requireNonNull(source, "source");
            if (rounds < 0) {
                throw new IllegalArgumentException("negative rounds for " + source + ": " + rounds);
            }
        }
    }

    private final LinkedHashMap<String, Long> rounds = new LinkedHashMap<>();
    /** Rounds set aside for the action under way, by source (each at most the source's rounds). */
    private final LinkedHashMap<String, Long> reserved = new LinkedHashMap<>();
    private String action;
    private boolean closed;
    /** An infinite ammo box is in: no rounds of its own, so it is in none of the sums. */
    private boolean box;
    private long changes;

    private AmmoAccount() {
    }

    public static AmmoAccount empty() {
        return new AmmoAccount();
    }

    /** An account holding these rounds (read from storage). Sources listed twice are added up. */
    public static AmmoAccount of(List<Entry> entries) {
        AmmoAccount a = new AmmoAccount();
        a.fill(entries);
        return a;
    }

    /** An account holding {@code free} free rounds (tests, and turrets made with a number of rounds). */
    public static AmmoAccount ofFree(long free) {
        AmmoAccount a = new AmmoAccount();
        if (free > 0) {
            a.rounds.put(AmmoCatalog.FREE, free);
        }
        return a;
    }

    private void fill(List<Entry> entries) {
        for (Entry e : entries) {
            if (AmmoCatalog.BOX_ID.equals(e.source())) {
                box |= e.rounds() > 0;
            } else if (e.rounds() > 0) {
                rounds.merge(e.source(), e.rounds(), Math::addExact);
            }
        }
        total(); // checks the sum fits
    }

    /**
     * Replaces everything with what storage holds (another server or an admin changed the unit). Refused while an
     * action is under way, so rounds set aside can't vanish under it.
     */
    public void load(List<Entry> entries) {
        if (action != null) {
            throw new IllegalStateException("ammo is in use by action " + action);
        }
        rounds.clear();
        box = false;
        fill(entries);
        changes++;
    }

    public long total() {
        long sum = 0;
        for (long n : rounds.values()) {
            sum = Math.addExact(sum, n);
        }
        return sum;
    }

    /** Rounds from one source (0 if none). */
    public long get(String source) {
        return rounds.getOrDefault(source, 0L);
    }

    /** Rounds of a source not set aside for the action under way. */
    public long available(String source) {
        return get(source) - reserved.getOrDefault(source, 0L);
    }

    /** True while an infinite ammo box is in the unit. */
    public boolean hasBox() {
        return box;
    }

    /** Every source with rounds, in the order they came in, then the infinite ammo box if one is in. */
    public List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : rounds.entrySet()) {
            out.add(new Entry(e.getKey(), e.getValue(), !AmmoCatalog.FREE.equals(e.getKey())));
        }
        if (box) {
            out.add(new Entry(AmmoCatalog.BOX_ID, 1, true));
        }
        return out;
    }

    /** Source → rounds, in the order they came in. */
    public Map<String, Long> asMap() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(rounds));
    }

    /** True while an action has rounds set aside: putting in, taking out and another action wait until it ends. */
    public boolean busy() {
        return action != null;
    }

    /** The action under way, or null. */
    public String action() {
        return action;
    }

    /** True once the unit was taken down and its rounds handed out: nothing changes it any more. */
    public boolean closed() {
        return closed;
    }

    /** Goes up with every change (for tests and for telling whether something changed). */
    public long changes() {
        return changes;
    }

    long reservedTotal() {
        long sum = 0;
        for (long n : reserved.values()) {
            sum += n;
        }
        return sum;
    }

    // ------------------------------------------------------------------ changes, for AmmoLedger only

    void add(String source, long n) {
        if (n <= 0) {
            return;
        }
        long now = get(source);
        Math.addExact(total(), n); // the whole account must still fit
        rounds.put(source, now + n);
        changes++;
    }

    void remove(String source, long n) {
        if (n <= 0) {
            return;
        }
        long left = get(source) - n;
        if (left < 0) {
            throw new IllegalStateException("taking " + n + " from " + source + " which has " + get(source));
        }
        if (left > 0) {
            rounds.put(source, left);
        } else {
            rounds.remove(source);
        }
        changes++;
    }

    /** Drops every round but keeps the infinite ammo box: a destroyed drone loses its ammo, never the box. */
    public void loseRounds() {
        boolean kept = box;
        load(List.of());
        box = kept;
    }

    void box(boolean in) {
        box = in;
        changes++;
    }

    void reserve(String actionId, Map<String, Long> bySource) {
        action = actionId;
        reserved.clear();
        reserved.putAll(bySource);
    }

    Map<String, Long> reserved() {
        return reserved;
    }

    void endAction() {
        action = null;
        reserved.clear();
    }

    void close() {
        rounds.clear();
        box = false;
        endAction();
        closed = true;
        changes++;
    }
}
