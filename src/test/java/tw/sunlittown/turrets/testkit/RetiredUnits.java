package tw.sunlittown.turrets.testkit;

import java.nio.file.Path;
import java.util.List;

/**
 * Drones and hand-held weapons that are no longer bundled. What they do (a flame jet, lightning, a straight rocket,
 * bringing the owner along, stabbing, sticking) is still there for types of an owner's own, so tests of it put these
 * files in the plugin's folder before it starts.
 */
public final class RetiredUnits {

    private static final List<String> DRONES = List.of("flamethrower", "lightning", "rocket", "teleport");

    private RetiredUnits() {
    }

    /** The four drones with their weapons; files that are there already stay. */
    public static void drones(Path folder) {
        for (String id : DRONES) {
            BurstTurret.write(folder, "drones/" + id + ".yml");
            BurstTurret.write(folder, "weapons/" + id + ".yml");
        }
    }

    /** The combat knife and the sticky grenade; files that are there already stay. */
    public static void guns(Path folder) {
        BurstTurret.write(folder, "guns/knife.yml");
        BurstTurret.write(folder, "guns/semtex.yml");
    }
}
