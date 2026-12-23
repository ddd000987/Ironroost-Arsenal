package tw.sunlittown.turrets.platform;

import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.meta.ItemMeta;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Textured menu buttons only supply a skin URL. Match the bundled level skins and leave custom skins alone. */
final class DroneIcons {
    private final Function<String, InputStream> resource;
    private Map<String, String> bundled;

    DroneIcons(Function<String, InputStream> resource) {
        this.resource = resource;
    }

    private Map<String, String> readSkins() {
        Map<String, String> keys = new HashMap<>();
        for (String id : List.of("machine_gun", "laser", "healing", "faf_missile", "mortar", "shield_generator")) {
            InputStream stream = resource.apply("drones/" + id + ".yml");
            if (stream == null) {
                continue;
            }
            var yaml = YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
            yaml.getValues(true).forEach((key, value) -> {
                if (key.endsWith(".head-texture") && value instanceof String url && !url.isBlank()) {
                    keys.put(url.trim(), "drone/" + id);
                }
            });
        }
        return keys;
    }

    void apply(ItemMeta meta, ModelMode mode, String texture) {
        if (mode == null) {
            return;
        }
        if (bundled == null) {
            bundled = readSkins();
        }
        String path = bundled.get(texture);
        if (path == null) {
            return;
        }
        if (mode == ModelMode.ITEM_MODEL) {
            meta.setItemModel(new NamespacedKey("ironroost", path));
        } else {
            BukkitVisuals.applyItemLook(meta, "", "ironroost:" + path);
        }
    }
}
