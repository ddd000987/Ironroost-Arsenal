package tw.sunlittown.ironroost.drone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who each player is fighting with: when either last attacked the other. Ids only, at most {@link #LIMIT} per player
 * (the oldest goes first), memory only, main thread only.
 */
final class GuardMemory {

    static final int LIMIT = 16;
    /** Foes the owner hit within so many ticks of the last one they hit are all what they are fighting now. */
    static final int FOCUS_TICKS = 20;

    /** How much a foe matters to the owner's drone; higher is first. */
    static final int NONE = 0, FOUGHT = 1, FOCUS = 2, ATTACKER = 3;

    /** The ticks of the last attack by the foe and by the owner ({@link Long#MIN_VALUE} = never). */
    private record Fight(long byFoe, long byOwner) {
        static final Fight NEW = new Fight(Long.MIN_VALUE, Long.MIN_VALUE);

        long last() {
            return Math.max(byFoe, byOwner);
        }
    }

    /** owner → foe → their fight, the one with the oldest last attack first. */
    private final Map<UUID, LinkedHashMap<UUID, Fight>> byOwner = new HashMap<>();

    /** The owner attacked {@code foe}, or ({@code byFoe}) was attacked by them. */
    void record(UUID owner, UUID foe, boolean byFoe, long now) {
        LinkedHashMap<UUID, Fight> foes = byOwner.computeIfAbsent(owner, k -> new LinkedHashMap<>());
        Fight was = foes.remove(foe); // to the newest end
        was = was == null ? Fight.NEW : was;
        foes.put(foe, byFoe ? new Fight(now, was.byOwner) : new Fight(was.byFoe, now));
        if (foes.size() > LIMIT) {
            var oldest = foes.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    /** True if there was an attack between the two after the tick {@code since}. */
    boolean remembers(UUID owner, UUID foe, long since) {
        Map<UUID, Fight> foes = byOwner.get(owner);
        Fight f = foes == null ? null : foes.get(foe);
        return f != null && f.last() > since;
    }

    /** The owner's foes attacked (or attacking) after {@code since}, most recent first, and how much each matters. */
    LinkedHashMap<UUID, Integer> ranks(UUID owner, long since) {
        LinkedHashMap<UUID, Integer> out = new LinkedHashMap<>();
        LinkedHashMap<UUID, Fight> foes = byOwner.get(owner);
        if (foes == null) {
            return out;
        }
        foes.values().removeIf(f -> f.last() <= since);
        long newest = foes.values().stream().mapToLong(Fight::byOwner).max().orElse(Long.MIN_VALUE);
        List<UUID> ids = new ArrayList<>(foes.keySet());
        Collections.reverse(ids);
        for (UUID id : ids) {
            Fight f = foes.get(id);
            out.put(id, f.byFoe > since ? ATTACKER : f.byOwner >= newest - FOCUS_TICKS ? FOCUS : FOUGHT);
        }
        return out;
    }

    void forget(UUID owner, UUID foe) {
        Map<UUID, Fight> foes = byOwner.get(owner);
        if (foes != null) {
            foes.remove(foe);
        }
    }

    /** Everything about one who died or left: their own fights, and their place in everyone else's. */
    void gone(UUID id) {
        byOwner.remove(id);
        byOwner.values().forEach(foes -> foes.remove(id));
    }
}
