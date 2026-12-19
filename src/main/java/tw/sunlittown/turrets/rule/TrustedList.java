package tw.sunlittown.turrets.rule;

import tw.sunlittown.turrets.model.Turret;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A turret's trusted players, kept in the turret's saved data under {@code trusted} as
 * {@code uuid:name;uuid:name}. Trusted players are never shot by that turret.
 */
public final class TrustedList {

    public static final String KEY = "trusted";

    private TrustedList() {
    }

    /** The trusted players, in the order they were added: id → last known name. */
    public static Map<UUID, String> of(Turret t) {
        Map<UUID, String> out = new LinkedHashMap<>();
        String raw = t.data().get(KEY);
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String entry : raw.split(";")) {
            int c = entry.indexOf(':');
            String id = c < 0 ? entry : entry.substring(0, c);
            String name = c < 0 ? "?" : entry.substring(c + 1);
            try {
                out.put(UUID.fromString(id.trim()), name.trim());
            } catch (IllegalArgumentException ignored) {
                // a broken entry is skipped (and dropped the next time the list is saved)
            }
        }
        return out;
    }

    public static boolean contains(Turret t, UUID player) {
        String raw = t.data().get(KEY);
        return raw != null && raw.contains(player.toString()) && of(t).containsKey(player);
    }

    /** Adds or renames. Returns false if already there under the same name. */
    public static boolean add(Turret t, UUID player, String name) {
        Map<UUID, String> m = of(t);
        String clean = name == null ? "?" : name.replace(";", "").replace(":", "");
        if (clean.equals(m.get(player))) {
            return false;
        }
        m.put(player, clean);
        write(t, m);
        return true;
    }

    public static boolean remove(Turret t, UUID player) {
        Map<UUID, String> m = of(t);
        if (m.remove(player) == null) {
            return false;
        }
        write(t, m);
        return true;
    }

    public static int size(Turret t) {
        return of(t).size();
    }

    private static void write(Turret t, Map<UUID, String> m) {
        if (m.isEmpty()) {
            t.data().remove(KEY);
            return;
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<UUID, String> e : m.entrySet()) {
            if (!b.isEmpty()) {
                b.append(';');
            }
            b.append(e.getKey()).append(':').append(e.getValue());
        }
        t.data().put(KEY, b.toString());
    }
}
