package tw.sunlittown.ironroost.drone;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tells damage-event listeners that the damage being dealt right now comes from a drone, which one and whose. Drone
 * damage is dealt in its owner's name (plan 7.3: the owner is the damage source while online), so protection plugins,
 * kills and peacekeeping see the owner as the attacker; this mark lets the plugin's own listeners know it was the
 * drone. Main thread only.
 */
public final class DroneDamage {

    /** The drone dealing damage now. */
    public record Source(UUID unitId, UUID owner, String typeId) {
    }

    private static Source current;

    private DroneDamage() {
    }

    /** The drone dealing damage at this moment, or null. */
    public static Source current() {
        return current;
    }

    static <T> T run(Source source, Supplier<T> damage) {
        Source before = current;
        current = source;
        try {
            return damage.get();
        } finally {
            current = before;
        }
    }
}
