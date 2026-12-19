package tw.sunlittown.ironroost.weapon;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * The behaviors the plugin knows (registered once at start) and the weapons read from {@code weapons/}
 * (replaced as a whole on every start or successful reload). One behavior can serve many weapons, and one
 * weapon many unit types of either kind.
 */
public final class WeaponRegistry {

    private final Map<String, WeaponBehavior> behaviors = new LinkedHashMap<>();
    private volatile Map<String, WeaponDef> weapons = Map.of();

    public void registerBehavior(WeaponBehavior behavior) {
        String id = behavior.id().toLowerCase(Locale.ROOT);
        if (behaviors.containsKey(id)) {
            throw new IllegalArgumentException("behavior '" + id + "' is already registered");
        }
        behaviors.put(id, behavior);
    }

    public WeaponBehavior behavior(String id) {
        return id == null ? null : behaviors.get(id.toLowerCase(Locale.ROOT));
    }

    /** The behavior with this id if it is of the given kind (a turret attack, for example), or null. */
    public <T> T behavior(String id, Class<T> type) {
        WeaponBehavior b = behavior(id);
        return type.isInstance(b) ? type.cast(b) : null;
    }

    public boolean hasBehavior(String id) {
        return behavior(id) != null;
    }

    /** Behavior ids in alphabetical order, for messages. */
    public Collection<String> behaviorIds() {
        return Collections.unmodifiableCollection(new TreeSet<>(behaviors.keySet()));
    }

    public WeaponDef weapon(String id) {
        return id == null ? null : weapons.get(id.toLowerCase(Locale.ROOT));
    }

    public Map<String, WeaponDef> weapons() {
        return weapons;
    }

    /** Swaps in a new set of weapons in one step. */
    public void replaceWeapons(Map<String, WeaponDef> loaded) {
        weapons = Map.copyOf(loaded);
    }
}
