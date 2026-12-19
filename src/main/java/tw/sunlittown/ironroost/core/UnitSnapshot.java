package tw.sunlittown.ironroost.core;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Everything about one unit at one revision, read-only. Shared code (targeting, ammo, combat, menus) reads
 * snapshots instead of the turret or drone objects, and writes back only through
 * {@link UnitPort#applyChange} with the revision it read.
 *
 * <p>{@code revision} goes up whenever anything else in the snapshot changes, whichever way the change was
 * made. {@code traits} holds extra values later features keep per unit; a trait can never use the name of a
 * core value ({@link #CORE_KEYS}), so it can't be mistaken for one.
 */
public record UnitSnapshot(UnitRef ref, long revision, int level, String group, double hp, double maxHp,
                           long wear, boolean enabled, TargetPrefs targets, AmmoView ammo,
                           Map<String, String> traits) {

    /** Names traits may not use, because they are the core values above. */
    public static final Set<String> CORE_KEYS = Set.of(
            "id", "unit", "owner", "kind", "type", "revision", "level", "group", "hp", "health", "max-hp",
            "wear", "enabled", "targets", "priority", "ammo");

    public UnitSnapshot {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(ammo, "ammo");
        Objects.requireNonNull(traits, "traits");
        if (revision < 1) {
            throw new IllegalArgumentException("revision starts at 1: " + revision);
        }
        if (level < 1) {
            throw new IllegalArgumentException("level starts at 1: " + level);
        }
        if (!(maxHp > 0) || !Double.isFinite(maxHp) || !(hp >= 0) || hp > maxHp) {
            throw new IllegalArgumentException("health must be 0.." + maxHp + ": " + hp);
        }
        if (wear < 0) {
            throw new IllegalArgumentException("wear can't be negative: " + wear);
        }
        for (Map.Entry<String, String> e : traits.entrySet()) {
            String problem = Traits.problem(e.getKey(), e.getValue());
            if (problem != null) {
                throw new IllegalArgumentException(problem);
            }
        }
        traits = Map.copyOf(new TreeMap<>(traits));
    }

    /** A copy at another revision (for ports that number revisions themselves). */
    public UnitSnapshot withRevision(long revision) {
        return new UnitSnapshot(ref, revision, level, group, hp, maxHp, wear, enabled, targets, ammo, traits);
    }

    /** True if everything but the revision is the same. */
    public boolean sameStateAs(UnitSnapshot other) {
        return other != null && withRevision(1).equals(other.withRevision(1));
    }

    /** Rules for trait names and values, shared by snapshots and changes. */
    public static final class Traits {

        public static final int MAX_KEY_LENGTH = 64;
        public static final int MAX_VALUE_LENGTH = 1024;

        private Traits() {
        }

        /** Why this trait isn't allowed, or null if it is. */
        public static String problem(String key, String value) {
            if (key == null || key.isEmpty() || key.length() > MAX_KEY_LENGTH) {
                return "trait name must be 1-" + MAX_KEY_LENGTH + " characters: " + key;
            }
            for (int i = 0; i < key.length(); i++) {
                char c = key.charAt(i);
                if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-' || c == '_')) {
                    return "trait name may only use a-z, 0-9, - and _: " + key;
                }
            }
            if (isCore(key)) {
                return "trait name is a core value: " + key;
            }
            if (value == null) {
                return "trait " + key + " has no value";
            }
            if (value.length() > MAX_VALUE_LENGTH) {
                return "trait " + key + " is longer than " + MAX_VALUE_LENGTH + " characters";
            }
            return null;
        }

        /** True if the name is one of {@link #CORE_KEYS} (any case). */
        public static boolean isCore(String key) {
            return key != null && CORE_KEYS.contains(key.toLowerCase(Locale.ROOT));
        }
    }
}
