package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.meta.ItemMeta;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The pictures the resource pack puts on menu buttons. The bundled menus.yml says which item each shared icon is; the
 * pack replaces the look of that item only where a button carries the icon's mark, so the item itself stays as it is, and
 * players without the pack see it. An item the server owner put in place of a bundled one is shown as it is to everyone.
 */
public final class MenuArt {

    /** The mark of the glass panes around the buttons: nothing is drawn for them on a pack with menu backgrounds. */
    static final String BLANK = "blank";
    /** What a pack with menu backgrounds has. */
    static final String FONT_FILE = "assets/ironroost/font/menu.json";
    private static final String ON = "_on";

    /** Icon to item, and the items of the panes, from the bundled menus.yml (lower case, as in the pack's paths). */
    private static final Map<String, String> ICONS = new LinkedHashMap<>();
    private static final Set<String> PANES = new TreeSet<>();
    /** The game's own look of each of those items, for every other use of it. */
    private static final Map<String, JsonObject> VANILLA = new TreeMap<>();

    static {
        try (InputStreamReader menus = open("menus.yml"); InputStreamReader looks = open("menu-items.json")) {
            YamlConfiguration layout = YamlConfiguration.loadConfiguration(menus);
            for (String key : layout.getKeys(false)) {
                ConfigurationSection s = layout.getConfigurationSection(key);
                if (key.equals("icons")) {
                    s.getKeys(false).forEach(icon -> ICONS.put(icon, s.getString(icon, "").toLowerCase(Locale.ROOT)));
                    continue;
                }
                for (String part : new String[] {"header", "footer", "filler"}) {
                    if (!s.getString(part, "").isBlank()) {
                        PANES.add(s.getString(part).toLowerCase(Locale.ROOT));
                    }
                }
            }
            JsonParser.parseReader(looks).getAsJsonObject().entrySet()
                    .forEach(e -> VANILLA.put(e.getKey(), e.getValue().getAsJsonObject()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private MenuArt() {
    }

    private static InputStreamReader open(String file) {
        InputStream in = MenuArt.class.getClassLoader().getResourceAsStream(file);
        return new InputStreamReader(java.util.Objects.requireNonNull(in, file), StandardCharsets.UTF_8);
    }

    /** The shared icons of the bundled menus.yml, each with its item. */
    static Map<String, String> icons() {
        return java.util.Collections.unmodifiableMap(ICONS);
    }

    /** Marks a button's item with an icon ({@code back}, {@code players_on}, {@code blank}); false when it has no picture. */
    public static boolean apply(ItemMeta meta, ModelMode mode, String art, Material material) {
        String item = material.name().toLowerCase(Locale.ROOT);
        String icon = art.endsWith(ON) ? art.substring(0, art.length() - ON.length()) : art;
        if (mode == null || !(art.equals(BLANK) ? PANES.contains(item) : item.equals(ICONS.get(icon)))) {
            return false;
        }
        if (mode == ModelMode.ITEM_MODEL) {
            meta.setItemModel(new NamespacedKey("ironroost", "menu/" + art));
        } else {
            var cmd = meta.getCustomModelDataComponent();
            cmd.setStrings(java.util.List.of("ironroost:menu/" + art));
            meta.setCustomModelDataComponent(cmd);
        }
        return true;
    }

    /** The marks a pack with these files has a look for: the mark, and the model (JSON) it shows. */
    static Map<String, String> looks(Set<String> files) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String icon : ICONS.keySet()) {
            if (files.contains(model(icon))) {
                String plain = ItemDefinitions.plain("ironroost:item/menu/" + icon);
                out.put(icon, plain);
                out.put(icon + ON, files.contains(model(icon + ON)) ? ItemDefinitions.plain("ironroost:item/menu/" + icon + ON) : plain);
            }
        }
        if (files.contains(FONT_FILE)) {
            out.put(BLANK, "{\"type\": \"minecraft:empty\"}");
        }
        return out;
    }

    private static String model(String icon) {
        return "assets/ironroost/models/item/menu/" + icon + ".json";
    }

    /** The flat models of the menu pictures in {@code files}, for those that come without a model of their own. */
    static Map<String, String> models(Set<String> files) {
        Map<String, String> out = new TreeMap<>();
        for (String icon : ICONS.keySet()) {
            for (String art : new String[] {icon, icon + ON}) {
                if (files.contains("assets/ironroost/textures/item/menu/" + art + ".png") && !files.contains(model(art))) {
                    out.put(model(art), "{\"parent\": \"minecraft:item/generated\", \"textures\": {\"layer0\": \"ironroost:item/menu/"
                            + art + "\"}}\n");
                }
            }
        }
        return out;
    }

    /** {@link #looks} by the item they are on: item, then mark to model. */
    static Map<String, Map<String, String>> byItem(Set<String> files) {
        Map<String, Map<String, String>> out = new TreeMap<>();
        looks(files).forEach((art, model) -> {
            if (art.equals(BLANK)) {
                PANES.forEach(pane -> out.computeIfAbsent(pane, k -> new LinkedHashMap<>()).put("ironroost:menu/" + art, model));
            } else {
                String icon = art.endsWith(ON) ? art.substring(0, art.length() - ON.length()) : art;
                out.computeIfAbsent(ICONS.get(icon), k -> new LinkedHashMap<>()).put("ironroost:menu/" + art, model);
            }
        });
        return out;
    }

    /** The game's own look of an item (JSON), or null for an item no bundled menu uses. */
    static String vanilla(String item) {
        JsonObject look = VANILLA.get(item);
        return look == null ? null : look.toString();
    }
}
