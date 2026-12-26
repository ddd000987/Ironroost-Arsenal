package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/** Changes one setting of a test server's config.yml and reloads. */
final class GunConfigs {

    static List<String> set(GunWorld w, String path, Object value) {
        File file = w.platform.dataFolder.resolve("config.yml").toFile();
        YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
        c.set(path, value);
        try {
            c.save(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return w.core.turrets().reload();
    }
}
