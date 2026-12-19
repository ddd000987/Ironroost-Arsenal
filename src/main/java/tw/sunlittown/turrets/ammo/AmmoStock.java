package tw.sunlittown.turrets.ammo;

import tw.sunlittown.turrets.model.Turret;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The ammo inside one turret, kept by kind so a player only ever gets back the kind of item they put in
 * (otherwise cheap ammo could be turned into a better kind). Saved in the turret's data as
 * {@code "arrow:32;shell:160"}. {@link #FREE} is ammo nobody put in (the starting ammo, or what an admin
 * set by command): it fires like any other but can't be taken out. The turret's {@code ammo} number is
 * always the total.
 */
public final class AmmoStock {

    public static final String KEY = "ammo-stock";
    public static final String FREE = "_free";

    private final Map<String, Long> rounds = new LinkedHashMap<>();

    private AmmoStock() {
    }

    public static AmmoStock of(Turret t) {
        AmmoStock s = new AmmoStock();
        String raw = t.data().get(KEY);
        if (raw != null) {
            for (String part : raw.split(";")) {
                int c = part.lastIndexOf(':');
                if (c <= 0) {
                    continue;
                }
                try {
                    long n = Long.parseLong(part.substring(c + 1).trim());
                    if (n > 0) {
                        s.rounds.merge(part.substring(0, c).trim(), n, Long::sum);
                    }
                } catch (NumberFormatException ignored) {
                    // a broken part is dropped
                }
            }
        }
        long known = s.total();
        if (known != t.ammo()) {
            // older data, or the number was changed by hand: the difference counts as free ammo
            long diff = t.ammo() - known;
            if (diff > 0) {
                s.rounds.merge(FREE, diff, Long::sum);
            } else {
                s.take(-diff, java.util.List.of());
            }
        }
        return s;
    }

    public long total() {
        long sum = 0;
        for (long n : rounds.values()) {
            sum += n;
        }
        return sum;
    }

    public long get(String id) {
        return rounds.getOrDefault(id, 0L);
    }

    public void add(String id, long n) {
        if (n > 0) {
            rounds.merge(id, n, Long::sum);
        }
    }

    public void remove(String id, long n) {
        long left = get(id) - n;
        if (left > 0) {
            rounds.put(id, left);
        } else {
            rounds.remove(id);
        }
    }

    /**
     * Uses up rounds: free ammo first, then the kinds in {@code order}, then anything else.
     * Returns how many were really taken.
     */
    public long take(long n, java.util.List<String> order) {
        long left = n;
        left -= takeFrom(FREE, left);
        for (String id : order) {
            left -= takeFrom(id, left);
        }
        for (String id : new java.util.ArrayList<>(rounds.keySet())) {
            left -= takeFrom(id, left);
        }
        return n - left;
    }

    private long takeFrom(String id, long want) {
        if (want <= 0) {
            return 0;
        }
        long have = get(id);
        long used = Math.min(have, want);
        remove(id, used);
        return used;
    }

    public Map<String, Long> all() {
        return Map.copyOf(rounds);
    }

    /** Every kind and its rounds, in the order they are kept (the order "anything else" is used up in). */
    public Map<String, Long> entries() {
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(rounds));
    }

    public void clear() {
        rounds.clear();
    }

    /** Writes the stock back into the turret (data and ammo total). */
    public void save(Turret t) {
        if (rounds.isEmpty()) {
            t.data().remove(KEY);
        } else {
            StringBuilder b = new StringBuilder();
            for (Map.Entry<String, Long> e : rounds.entrySet()) {
                if (!b.isEmpty()) {
                    b.append(';');
                }
                b.append(e.getKey()).append(':').append(e.getValue());
            }
            t.data().put(KEY, b.toString());
        }
        t.setAmmo(total());
    }
}
