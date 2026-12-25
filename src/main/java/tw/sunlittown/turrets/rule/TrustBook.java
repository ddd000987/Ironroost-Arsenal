package tw.sunlittown.turrets.rule;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Every player's one trusted list: their turrets, their drones and their guns all go by it. The lists of everyone who
 * owns a turret here are kept while they are away too, since their turrets go on shooting. They are saved with the
 * player's profile. Main thread only.
 */
public final class TrustBook {

    /** Who reads and saves the lists of the players that are here (the drone part, with the rest of their profile). */
    public interface Keeper {
        /** True if the player's list has been read and may be changed on this server now. */
        boolean ready(UUID owner);

        /** True while this server's copy of the list is the newest one (they are here, or their changes aren't saved yet). */
        boolean holds(UUID owner);

        /** The list was changed and must be saved. */
        void changed(UUID owner);

        /** Lists that are only kept in memory (the turret part running alone). */
        Keeper NONE = new Keeper() {
            public boolean ready(UUID owner) { return true; }
            public boolean holds(UUID owner) { return true; }
            public void changed(UUID owner) { }
        };
    }

    private final BooleanSupplier enabled;
    private final Map<UUID, Map<UUID, String>> lists = new HashMap<>();
    private Keeper keeper = Keeper.NONE;

    public TrustBook(BooleanSupplier enabled) {
        this.enabled = enabled;
    }

    public void keeper(Keeper k) {
        this.keeper = k;
    }

    public Keeper keeper() {
        return keeper;
    }

    /** True if {@code owner} trusts {@code other} (never while trusted lists are switched off). */
    public boolean trusts(UUID owner, UUID other) {
        Map<UUID, String> list = lists.get(owner);
        return list != null && list.containsKey(other) && enabled.getAsBoolean();
    }

    /** The players {@code owner} trusts: id → last known name. */
    public Map<UUID, String> of(UUID owner) {
        return Collections.unmodifiableMap(lists.getOrDefault(owner, Map.of()));
    }

    public void add(UUID owner, UUID other, String name) {
        lists.computeIfAbsent(owner, k -> new LinkedHashMap<>()).put(other, name == null ? "?" : name);
        keeper.changed(owner);
    }

    /** Returns false if they weren't on the list. */
    public boolean remove(UUID owner, UUID other) {
        Map<UUID, String> list = lists.get(owner);
        if (list == null || list.remove(other) == null) {
            return false;
        }
        keeper.changed(owner);
        return true;
    }

    /** Puts a list read from the database in place of the one here. */
    public void loaded(UUID owner, Map<UUID, String> list) {
        lists.put(owner, new LinkedHashMap<>(list));
    }

    /** Forgets the lists nobody here needs. */
    public void retain(Predicate<UUID> needed) {
        lists.keySet().removeIf(owner -> !needed.test(owner));
    }

    public void clear() {
        lists.clear();
    }
}
