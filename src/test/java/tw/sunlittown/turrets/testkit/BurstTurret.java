package tw.sunlittown.turrets.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The burst turret and its weapon, bundled up to 1.0: a plain turret that hits at once. Every fake server has them as
 * files its owner made, so tests have a turret without shells in the air, whatever the bundled ones turn into.
 */
public final class BurstTurret {

    private BurstTurret() {
    }

    /** Puts the two files in the plugin's folder unless it has them (or the turret's old one in types/) already. */
    public static void install(Path folder) {
        if (!Files.exists(folder.resolve("types/burst.yml"))) {
            write(folder, "turrets/burst.yml");
        }
        write(folder, "weapons/burst.yml");
    }

    private static void write(Path folder, String file) {
        Path path = folder.resolve(file);
        if (Files.exists(path)) {
            return;
        }
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, text(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String text(String file) {
        try (InputStream in = BurstTurret.class.getClassLoader().getResourceAsStream("fixtures/" + file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
