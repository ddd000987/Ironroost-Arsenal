package tw.sunlittown.turrets.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A server set up with many ammo kinds: units that take several, items worth more than one round, ordinary items as
 * ammo. The bundled six don't use these features, so the tests of the ammo system itself use this fixed set (the
 * ammo.yml and unit ammo lists of an earlier release) instead of the bundled balance. Call before the core starts.
 */
public final class LegacyAmmo {

    private LegacyAmmo() {
    }

    public static void install(Path folder) {
        installKinds(folder);
        change(folder, "guns/sniper.yml", "[rifle-round]", "[sniper-round]");
        change(folder, "guns/sniper.yml", "ammo-per-shot: 4", "ammo-per-shot: 1");
    }

    /**
     * Only the old ammo.yml, as an owner's own file: the files of an old folder still find their kinds, and the
     * bundled kinds it lacks are added by the plugin.
     */
    public static void catalogue(Path folder) {
        write(folder, "ammo.yml", resource("legacy-ammo/ammo.yml"));
    }

    /** {@link #install} without the bundled sniper rifle, for tests that keep guns/ to their own files. */
    public static void installKinds(Path folder) {
        if (Files.exists(folder.resolve("ammo.yml"))) {
            return; // set up already
        }
        BurstTurret.install(folder);
        RetiredUnits.drones(folder);
        write(folder, "ammo.yml", resource("legacy-ammo/ammo.yml"));
        // the bundled kinds count as offered already, so they aren't added to this catalogue
        StringBuilder offered = new StringBuilder();
        for (String kind : new String[] {"pistol-round", "rifle-round", "shotgun-shell", "light-shell", "heavy-shell",
                "rocket", "energy-cell"}) {
            offered.append("ammo.yml:items.").append(kind).append('\n');
        }
        write(folder, "data/bundled-list-entries.txt", offered.toString());
        weapon(folder, "burst", "rifle-round", "arrow", "spectral", "shell", "light");
        weapon(folder, "slowness", "energy-cell", "arrow", "spectral", "shell");
        weapon(folder, "siege", "heavy-shell", "shell", "tnt");
        weapon(folder, "rapid", "light-shell", "shell");
        weapon(folder, "machine_gun", "rifle-round", "light");
        weapon(folder, "laser", "energy-cell", "energy");
        weapon(folder, "flamethrower", "energy-cell", "fuel");
        weapon(folder, "mortar", "heavy-shell", "warhead");
        weapon(folder, "rocket", "rocket", "warhead");
        weapon(folder, "faf_missile", "rocket", "guided");
        weapon(folder, "lightning", "energy-cell", "energy");
        weapon(folder, "shield_generator", "energy-cell", "shield_cell");
        weapon(folder, "teleport", "energy-cell", "phase_cell");
        perShot(folder, "faf_missile", 2, 1);
        perShot(folder, "lightning", 2, 1);
        perShot(folder, "shield_generator", 2, 1);
        perShot(folder, "teleport", 5, 2);
        change(folder, "drones/healing.yml", "- energy-cell", "- medical");
        change(folder, "drones/teleport.yml", "max-ammo: 160", "max-ammo: 64");
        change(folder, "drones/teleport.yml", "max-ammo: 320", "max-ammo: 128");
        change(folder, "drones/teleport.yml", "rounds-per-shot: 12", "rounds-per-shot: 5");
        change(folder, "turrets/example-custom.yml", "- energy-cell", "- arrow");
    }

    private static void weapon(Path folder, String id, String bundled, String... kinds) {
        StringBuilder list = new StringBuilder();
        for (String kind : kinds) {
            list.append(list.isEmpty() ? "" : "\n    ").append("- ").append(kind);
        }
        change(folder, "weapons/" + id + ".yml", "- " + bundled, list.toString());
    }

    private static void perShot(Path folder, String weapon, int bundled, int old) {
        change(folder, "weapons/" + weapon + ".yml", "rounds-per-shot: " + bundled, "rounds-per-shot: " + old);
    }

    /** Writes the bundled file (or what an earlier change made of it) with one text replaced. */
    private static void change(Path folder, String file, String from, String to) {
        try {
            Path path = folder.resolve(file);
            String text = Files.exists(path) ? Files.readString(path) : resource(file);
            if (!text.contains(from)) {
                if (text.contains(to)) {
                    return; // done already
                }
                throw new AssertionError(file + " has no '" + from + "'");
            }
            write(folder, file, text.replace(from, to));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path folder, String file, String text) {
        try {
            Path path = folder.resolve(file);
            Files.createDirectories(path.getParent());
            Files.writeString(path, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String resource(String name) {
        try (InputStream in = LegacyAmmo.class.getClassLoader().getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
