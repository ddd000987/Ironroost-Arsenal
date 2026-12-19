package tw.sunlittown.turrets.combat;

import tw.sunlittown.turrets.model.Turret;

/**
 * Tells damage-event listeners that the damage being dealt right now comes from a turret, and which one.
 * Main thread only.
 */
public final class TurretDamage {

    private static Turret current;

    private TurretDamage() {
    }

    /** The turret dealing damage at this moment, or null. */
    public static Turret current() {
        return current;
    }

    static void run(Turret turret, Runnable damage) {
        Turret before = current;
        current = turret;
        try {
            damage.run();
        } finally {
            current = before;
        }
    }
}
