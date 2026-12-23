package tw.sunlittown.turrets.testkit;

import java.nio.file.Path;
import java.util.List;

/**
 * The six drones and the weapons only they fire, with numbers made for tests. Every fake server has them as files its
 * owner made, so tests of the rules (ammo, payment, protection, menus …) never depend on the bundled balance.
 */
public final class TestDrones {

    public static final List<String> IDS = List.of("machine_gun", "laser", "healing", "mortar", "faf_missile", "shield_generator");

    private TestDrones() {
    }

    /** Puts the files in the plugin's folder; ones that are there already stay. */
    public static void install(Path folder) {
        for (String id : IDS) {
            BurstTurret.write(folder, "drones/" + id + ".yml");
            if (!id.equals("healing")) { // the healing turret's own bundled weapon
                BurstTurret.write(folder, "weapons/" + id + ".yml");
            }
        }
    }
}
