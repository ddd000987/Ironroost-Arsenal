package tw.sunlittown.ironroost.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * A set of new values for one unit, applied all at once or not at all by {@link UnitPort#applyChange}.
 * A null field means "leave as it is". For {@code targets}, only the groups it names are switched; groups it
 * doesn't name stay as they are, and its priority replaces the old one. There is deliberately no way to change
 * ammo here: only the ammo service changes rounds.
 */
public record UnitChange(Integer level, Boolean enabled, TargetPrefs targets, Double hp, Long wear,
                         Map<String, String> setTraits, Set<String> removeTraits) {

    public UnitChange {
        setTraits = setTraits == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(setTraits));
        removeTraits = removeTraits == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(removeTraits));
    }

    public static Builder builder() {
        return new Builder();
    }

    /** True if the change sets nothing. */
    public boolean isEmpty() {
        return level == null && enabled == null && targets == null && hp == null && wear == null
                && setTraits.isEmpty() && removeTraits.isEmpty();
    }

    /**
     * Why this change can't be applied to any unit (a bad trait name, a level below 1…), or null. Ports add their
     * own checks (the highest level, known target groups…) on top of this.
     */
    public String problem() {
        if (level != null && level < 1) {
            return "level must be at least 1: " + level;
        }
        if (hp != null && (!Double.isFinite(hp) || hp < 0)) {
            return "health must be a number of 0 or more: " + hp;
        }
        if (wear != null && wear < 0) {
            return "wear can't be negative: " + wear;
        }
        for (Map.Entry<String, String> e : setTraits.entrySet()) {
            String p = UnitSnapshot.Traits.problem(e.getKey(), e.getValue());
            if (p != null) {
                return p;
            }
            if (removeTraits.contains(e.getKey())) {
                return "trait " + e.getKey() + " is both set and removed";
            }
        }
        for (String k : removeTraits) {
            String p = UnitSnapshot.Traits.problem(k, "");
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    public static final class Builder {
        private Integer level;
        private Boolean enabled;
        private TargetPrefs targets;
        private Double hp;
        private Long wear;
        private final Map<String, String> setTraits = new LinkedHashMap<>();
        private final Set<String> removeTraits = new LinkedHashSet<>();

        public Builder level(int level) { this.level = level; return this; }
        public Builder enabled(boolean enabled) { this.enabled = enabled; return this; }
        public Builder targets(TargetPrefs targets) { this.targets = targets; return this; }
        public Builder hp(double hp) { this.hp = hp; return this; }
        public Builder wear(long wear) { this.wear = wear; return this; }
        public Builder trait(String key, String value) { setTraits.put(key, value); return this; }
        public Builder removeTrait(String key) { removeTraits.add(key); return this; }

        public UnitChange build() {
            return new UnitChange(level, enabled, targets, hp, wear, setTraits, removeTraits);
        }
    }
}
