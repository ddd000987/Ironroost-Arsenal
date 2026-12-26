package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/**
 * The burning motor of a rocket or missile, the trail named {@code motor} in the files: puffs of smoke behind it and a
 * flame, which is part of what shows it ({@link ProjectileDisplay#burn}).
 */
public final class Motor {

    public static final String NAME = "motor";
    /** Blocks from its start on which it leaves no smoke, so that who fired it still sees where they aim. */
    static final double CLEAR = 4;
    /** Blocks between two puffs of smoke, however fast it flies. */
    private static final double PUFFS = 0.8;
    /** How far behind it the smoke starts: where its flame ends. */
    private static final double BEHIND = 1.2;

    private Motor() {
    }

    public static boolean is(String trail) {
        return NAME.equalsIgnoreCase(trail);
    }

    /** Draws one tick of a trail: the smoke of this one, or a little of the particle {@code trail} names. */
    public static void trail(Visuals visuals, String trail, Location at, Vector step, Vector before, double flown) {
        if (is(trail)) {
            smoke(visuals, at, step, before, flown);
        } else {
            visuals.farParticle(at, trail, 1, 0.02);
        }
    }

    /**
     * One tick of the smoke of something that came {@code step} to {@code at}, {@code flown} blocks from its start.
     * Players see it glide there during the coming tick, so the smoke is put behind where it was: along {@code before},
     * its step of the last tick, or the smoke would stick out of every turn.
     */
    public static void smoke(Visuals visuals, Location at, Vector step, Vector before, double flown) {
        double length = before.length();
        if (flown < CLEAR + step.length() || length < 1e-6) {
            return;
        }
        Location from = at.clone().subtract(step);
        int puffs = Math.max(1, (int) Math.round(length / PUFFS));
        for (int i = 0; i < puffs; i++) {
            visuals.farParticle(from.clone().subtract(before.clone().multiply(BEHIND / length + i / (double) puffs)), "CAMPFIRE_COSY_SMOKE", 1, 0.04);
        }
    }
}
