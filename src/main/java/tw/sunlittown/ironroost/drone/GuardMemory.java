package tw.sunlittown.ironroost.drone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who each player is fighting with, and when the last attack between the two was (guard mode). Ids only, at most
 * {@link #LIMIT} per player (the oldest goes first), memory only, main thread only.
 */
final class GuardMemory {

    static final int LIMIT = 16;

    /** owner → foe → tick of the last attack, oldest first. */
    private final Map<UUID, LinkedHashMap<UUID, Long>> byOwner = new HashMap<>();

    void record(UUID owner, UUID foe, long now) {
        LinkedHashMap<UUID, Long> foes = byOwner.computeIfAbsent(owner, k -> new LinkedHashMap<>());
        foes.remove(foe); // to the newest end
        foes.put(foe, now);
        if (foes.size() > LIMIT) {
            var oldest = foes.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    /** True if there was an attack between the two after the tick {@code since}. */
    boolean remembers(UUID owner, UUID foe, long since) {
        Map<UUID, Long> foes = byOwner.get(owner);
        Long at = foes == null ? null : foes.get(foe);
        return at != null && at > since;
    }

    /** The owner's foes attacked (or attacking) after {@code since}, most recent first; older ones are dropped. */
    List<UUID> foes(UUID owner, long since) {
        LinkedHashMap<UUID, Long> foes = byOwner.get(owner);
        if (foes == null) {
            return List.of();
        }
        foes.values().removeIf(at -> at <= since);
        List<UUID> out = new ArrayList<>(foes.keySet());
        Collections.reverse(out);
        return out;
    }

    void forget(UUID owner, UUID foe) {
        Map<UUID, Long> foes = byOwner.get(owner);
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
