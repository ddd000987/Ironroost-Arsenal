package tw.sunlittown.turrets.combat;

/**
 * Marks a real explosion made by a siege shell (to break blocks) while it happens, so the listeners know that
 * its damage to entities was already dealt by the plugin and that it must not hurt turrets unless allowed.
 * Main thread only.
 */
public final class TurretExplosion {

    private static boolean active;
    private static boolean damagesTurrets;

    private TurretExplosion() {
    }

    public static boolean active() { return active; }

    /** True if the explosion going on now may damage turrets. */
    public static boolean damagesTurrets() { return damagesTurrets; }

    public static void run(boolean mayDamageTurrets, Runnable explosion) {
        boolean before = active, beforeTurrets = damagesTurrets;
        active = true;
        damagesTurrets = mayDamageTurrets;
        try {
            explosion.run();
        } finally {
            active = before;
            damagesTurrets = beforeTurrets;
        }
    }
}
