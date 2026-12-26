package tw.sunlittown.ironroost.gun.damage;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tells listeners that the damage being dealt right now comes from a gun or a thrown weapon, which type and whose:
 * by the time it lands the shooter may hold something else. Main thread only.
 */
public final class ShotDamage {

    /** The weapon dealing damage now. */
    public record Source(UUID shooter, String gunType) {
    }

    private static Source current;

    private ShotDamage() {
    }

    /** The weapon dealing damage at this moment, or null. */
    public static Source current() {
        return current;
    }

    public static <T> T run(Source source, Supplier<T> damage) {
        Source before = current;
        current = source;
        try {
            return damage.get();
        } finally {
            current = before;
        }
    }
}
