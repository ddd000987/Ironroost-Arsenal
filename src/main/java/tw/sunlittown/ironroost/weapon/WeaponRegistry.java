package tw.sunlittown.ironroost.weapon;

import tw.sunlittown.ironroost.core.UnitKind;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The behaviors the plugin knows (registered once at start) and the weapons read from {@code weapons/}
 * (replaced as a whole on every start or successful reload). One behavior can serve many weapons, and one
 * weapon many unit types of either kind.
 *
 * <p>A behavior is written once per kind of unit that carries it: the turret side is the registered behavior itself
 * (a {@code tw.sunlittown.turrets.combat.AttackBehavior}); a drone side is {@linkplain #attach attached} to the same
 * id. Firing always looks the side up here by the weapon's behavior id, so there is no second list of weapons.
 */
public final class WeaponRegistry {

    private final Map<String, WeaponBehavior> behaviors = new LinkedHashMap<>();
    /** Other sides of a behavior (a drone side of a turret behavior, for example), by id. */
    private final Map<String, List<Side>> sides = new LinkedHashMap<>();

    /** One more side of a behavior: the kind of unit it serves and the object that does the work. */
    private record Side(UnitKind kind, Object impl) {
    }

    /** A registered behavior together with the kinds its attached sides add. */
    private record Joined(WeaponBehavior base, Set<UnitKind> kinds) implements WeaponBehavior {
        public String id() { return base.id(); }
    }
    private volatile Map<String, WeaponDef> weapons = Map.of();

    public void registerBehavior(WeaponBehavior behavior) {
        String id = behavior.id().toLowerCase(Locale.ROOT);
        if (behaviors.containsKey(id)) {
            throw new IllegalArgumentException("behavior '" + id + "' is already registered");
        }
        behaviors.put(id, behavior);
    }

    /**
     * Adds another side to a behavior: the object that makes units of {@code kind} carry it (a drone side of the
     * hitscan behavior, for example). Registers a behavior first if none has this id yet, made from the side itself
     * when it is a {@link WeaponBehavior}. One side per kind.
     */
    public void attach(String id, UnitKind kind, Object side) {
        String key = id.toLowerCase(Locale.ROOT);
        WeaponBehavior base = behaviors.get(key);
        if (base == null) {
            if (!(side instanceof WeaponBehavior b) || !b.id().equalsIgnoreCase(key)) {
                throw new IllegalArgumentException("behavior '" + key + "' isn't registered");
            }
            behaviors.put(key, b);
            return;
        }
        List<Side> list = sides.computeIfAbsent(key, k -> new java.util.ArrayList<>());
        if (list.stream().anyMatch(s -> s.kind() == kind)) {
            throw new IllegalArgumentException("behavior '" + key + "' already has a " + kind + " side");
        }
        list.add(new Side(kind, side));
    }

    /**
     * Adds a behavior for drones only, from another plugin (the public API): a new id whose drone side is
     * {@code droneSide}. Returns false (nothing changed) if the id is already used.
     */
    public synchronized boolean registerDroneOnly(String id, Object droneSide) {
        String key = id == null ? "" : id.toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z0-9_-]{1,32}") || behaviors.containsKey(key)) {
            return false;
        }
        behaviors.put(key, new WeaponBehavior() {
            public String id() { return key; }
            public Set<UnitKind> kinds() { return Set.of(UnitKind.DRONE); }
        });
        sides.computeIfAbsent(key, k -> new java.util.ArrayList<>()).add(new Side(UnitKind.DRONE, droneSide));
        return true;
    }

    /** The behavior with this id, its kinds including those its attached sides add; null if there is none. */
    public WeaponBehavior behavior(String id) {
        if (id == null) {
            return null;
        }
        String key = id.toLowerCase(Locale.ROOT);
        WeaponBehavior b = behaviors.get(key);
        List<Side> more = sides.get(key);
        if (b == null || more == null || more.isEmpty()) {
            return b;
        }
        Set<UnitKind> kinds = EnumSet.noneOf(UnitKind.class);
        kinds.addAll(b.kinds());
        more.forEach(s -> kinds.add(s.kind()));
        return new Joined(b, Set.copyOf(kinds));
    }

    /**
     * The side of the behavior with this id that is of the given type (a turret attack, a drone weapon …), or null:
     * the registered behavior itself if it is one, else an attached side.
     */
    public <T> T behavior(String id, Class<T> type) {
        if (id == null) {
            return null;
        }
        String key = id.toLowerCase(Locale.ROOT);
        WeaponBehavior b = behaviors.get(key);
        if (type.isInstance(b)) {
            return type.cast(b);
        }
        for (Side s : sides.getOrDefault(key, List.of())) {
            if (type.isInstance(s.impl())) {
                return type.cast(s.impl());
            }
        }
        return null;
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
