package tw.sunlittown.ironroost.gun;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;

/**
 * The gun types in use, replaced whole when the files are read again and accepted (so a broken file on
 * {@code /ars reload} leaves the guns as they were). {@link #version} goes up on each replacement.
 */
public final class GunRegistry {

    private volatile Map<String, GunType> types = Map.of();
    private volatile long version;

    /** The type with this id (case doesn't matter), or null. */
    public GunType get(String id) {
        return id == null ? null : types.get(id.toLowerCase(Locale.ROOT));
    }

    /** Every type, by id, in file name order. */
    public Map<String, GunType> all() {
        return types;
    }

    public Collection<GunType> types() {
        return types.values();
    }

    public long version() {
        return version;
    }

    /** Puts these types in use instead of the ones before. */
    public void replace(Map<String, GunType> next) {
        types = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(next));
        version++;
    }
}
