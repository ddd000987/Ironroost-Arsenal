package tw.sunlittown.turrets.combat;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** All attack kinds by id. */
public final class AttackRegistry {

    private final Map<String, AttackBehavior> attacks = new ConcurrentHashMap<>();

    public void register(AttackBehavior a) {
        attacks.put(a.id().toLowerCase(Locale.ROOT), a);
    }

    public AttackBehavior get(String id) {
        return id == null ? null : attacks.get(id.toLowerCase(Locale.ROOT));
    }

    public boolean has(String id) {
        return get(id) != null;
    }
}
