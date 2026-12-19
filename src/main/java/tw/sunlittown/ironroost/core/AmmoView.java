package tw.sunlittown.ironroost.core;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The rounds a unit holds, by where they came from (an ammo id, or a source such as free starting rounds).
 * The total is always the sum of the parts; there is no second count that could disagree. Read-only: only the
 * ammo service changes rounds, never a unit port.
 */
public record AmmoView(Map<String, Long> rounds) {

    public static final AmmoView EMPTY = new AmmoView(Map.of());

    public AmmoView {
        Objects.requireNonNull(rounds, "rounds");
        TreeMap<String, Long> clean = new TreeMap<>();
        long sum = 0;
        for (Map.Entry<String, Long> e : rounds.entrySet()) {
            long n = Objects.requireNonNull(e.getValue(), e.getKey());
            if (n < 0) {
                throw new IllegalArgumentException("negative rounds for " + e.getKey() + ": " + n);
            }
            if (n > 0) {
                clean.put(e.getKey(), n);
                sum = Math.addExact(sum, n);
            }
        }
        rounds = Map.copyOf(clean);
    }

    /** All rounds together. */
    public long total() {
        long sum = 0;
        for (long n : rounds.values()) {
            sum += n;
        }
        return sum;
    }

    /** Rounds from one source (0 if none). */
    public long get(String source) {
        return rounds.getOrDefault(source, 0L);
    }
}
