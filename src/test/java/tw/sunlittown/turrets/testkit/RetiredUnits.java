package tw.sunlittown.turrets.testkit;

import java.nio.file.Path;

/**
 * Hand-held weapons that are no longer bundled. What they do (stabbing, sticking) is still there for types of an
 * owner's own, so tests of it put these files in the plugin's folder before it starts.
 */
public final class RetiredUnits {

    private RetiredUnits() {
    }

    /** The combat knife and the sticky grenade; files that are there already stay. */
    public static void guns(Path folder) {
        BurstTurret.write(folder, "guns/knife.yml");
        BurstTurret.write(folder, "guns/semtex.yml");
    }
}
