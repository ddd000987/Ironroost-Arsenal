package tw.sunlittown.ironroost.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Every unit's {@link UnitRuntime}, made the first time a unit is seen. Kept across reloads (cooldowns and locks
 * carry on); forgetting a unit starts a new generation for it. Main thread only.
 */
public final class RuntimeTable {

    private final Map<UUID, UnitRuntime> byUnit = new HashMap<>();
    private final Map<UUID, Long> generations = new HashMap<>();
    private long nextGeneration = 1;

    /** The unit's runtime, made now if it has none: it may scan and act at {@code firstScan}. */
    public UnitRuntime get(UUID unitId, long firstScan) {
        // called for every unit on every tick: a plain lookup first, so the common case allocates nothing
        UnitRuntime r = byUnit.get(unitId);
        if (r == null) {
            long gen = nextGeneration++;
            generations.put(unitId, gen);
            r = new UnitRuntime(unitId, gen, firstScan, firstScan);
            byUnit.put(unitId, r);
        }
        return r;
    }

    /** The unit's runtime, or null if it has none. */
    public UnitRuntime find(UUID unitId) {
        return byUnit.get(unitId);
    }

    /** The unit's current generation, or 0 if it has none (removed or never seen). */
    public long generation(UUID unitId) {
        UnitRuntime r = byUnit.get(unitId);
        return r == null ? 0 : r.generation();
    }

    /** Forgets the unit: its lock and timers go, and anything in flight from it sees its source gone. */
    public void forget(UUID unitId) {
        byUnit.remove(unitId);
        generations.remove(unitId);
    }

    /** Forgets every unit not in {@code keep} (after units disappear some other way). */
    public void retain(java.util.Collection<UUID> keep) {
        java.util.Set<UUID> k = new java.util.HashSet<>(keep);
        byUnit.keySet().removeIf(id -> !k.contains(id));
        generations.keySet().removeIf(id -> !k.contains(id));
    }

    public int size() {
        return byUnit.size();
    }

    /** True while this generation of the unit is still the current one (its source is still there). */
    public boolean current(UUID unitId, long generation) {
        return generation != 0 && generation(unitId) == generation;
    }
}
