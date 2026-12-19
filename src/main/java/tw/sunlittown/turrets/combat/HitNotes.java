package tw.sunlittown.turrets.combat;

/**
 * Notes about the hit being dealt right now (was it a critical hit, did a shield stop it), so that later
 * steps of the same hit (damage numbers, on-hit effects) can see what earlier steps decided. Main thread only;
 * {@link FireContext#hit} and {@link FireContext#heal} reset it at the start of every hit.
 */
public final class HitNotes {

    private static boolean critical;
    private static boolean blocked;
    private static boolean heal;
    private static org.bukkit.Location from;

    private HitNotes() {
    }

    static void reset(boolean healing, org.bukkit.Location source) {
        critical = false;
        blocked = false;
        heal = healing;
        from = source;
    }

    /** Where the hit comes from (the turret's muzzle, or where a shell landed). */
    public static org.bukkit.Location from() { return from; }

    public static boolean critical() { return critical; }
    public static void markCritical() { critical = true; }
    /** True if a shield stopped some or all of the hit. */
    public static boolean blocked() { return blocked; }
    public static void markBlocked() { blocked = true; }
    /** True while a heal (not damage) is being dealt. */
    public static boolean heal() { return heal; }
}
