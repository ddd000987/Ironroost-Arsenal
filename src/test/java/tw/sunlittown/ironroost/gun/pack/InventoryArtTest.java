package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonParser;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryArtTest {
    private static Map<String, byte[]> files(String theme, ModelMode mode) {
        var section = new YamlConfiguration();
        section.set("theme", theme);
        var problems = new ArrayList<String>();
        var settings = PackSettings.read(section, problems);
        assertTrue(problems.isEmpty());
        java.util.function.Function<String, java.io.InputStream> jar = InventoryArtTest.class.getClassLoader()::getResourceAsStream;
        var assets = PackBuilder.builtIn(jar, PackStyle.bundled(jar).get(settings.theme()));
        var result = PackBuilder.build(assets, Map.of(), settings, mode,
                List.of(new PackModel("airstrike", "red_dye"), new PackModel("rifle", "iron_hoe")));
        assertTrue(result.warnings().isEmpty());
        return result.entries();
    }

    @Test
    void everyStyleShowsEveryPieceOfInventoryArt() {
        for (String style : PackStyle.bundled(InventoryArtTest.class.getClassLoader()::getResourceAsStream).keySet()) {
            var pack = files(style, ModelMode.CUSTOM_MODEL_DATA);
            assertNotNull(pack.get("pack.png"));
            for (InventoryArt art : InventoryArt.values()) {
                String path = "assets/minecraft/items/" + art.material + ".json";
                var selector = JsonParser.parseString(new String(pack.get(path), StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonObject("model");
                assertTrue(selector.has("fallback"));
                var cases = selector.getAsJsonArray("cases");
                assertEquals("ironroost:" + art.path(), cases.get(0).getAsJsonObject().get("when").getAsString());
                if (art == InventoryArt.SHOTGUN) {
                    assertEquals("ironroost:airstrike", cases.get(1).getAsJsonObject().get("when").getAsString());
                }
                assertNotNull(pack.get("assets/ironroost_gear/models/item/" + art.id + ".json"));
            }
        }
    }

    @Test
    void modernItemsAreLitFromTheFrontInMenus() {
        var pack = files("modern", ModelMode.ITEM_MODEL);
        int guns = 0;
        for (var file : pack.entrySet()) {
            String path = file.getKey();
            boolean gun = path.startsWith("assets/ironroost/models/item/gun/");
            boolean drone = path.matches("assets/ironroost/models/item/drone/(?!machine_gun_(body|rotor)).*\\.json");
            boolean gear = path.startsWith("assets/ironroost_gear/models/item/");
            if (!gun && !drone && !gear) {
                continue;
            }
            var model = JsonParser.parseString(new String(file.getValue(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (model.has("parent")) {
                continue; // takes it from its parent
            }
            assertTrue(model.has("gui_light"), path);
            assertEquals("front", model.get("gui_light").getAsString(), path);
            guns += gun ? 1 : 0;
        }
        assertEquals(17, guns);
    }

    @Test
    void markedEquipmentUsesTheSameKeyInBothModes() {
        var pack = files("modern", ModelMode.ITEM_MODEL);
        for (InventoryArt art : InventoryArt.values()) {
            var meta = mock(ItemMeta.class);
            var cmd = mock(CustomModelDataComponent.class);
            when(meta.getCustomModelDataComponent()).thenReturn(cmd);
            var item = Material.valueOf(art.material.toUpperCase(Locale.ROOT));
            assertTrue(InventoryArt.apply(meta, ModelMode.CUSTOM_MODEL_DATA, art.id, item));
            verify(cmd).setStrings(List.of("ironroost:" + art.path()));
            verify(meta).setCustomModelDataComponent(cmd);
            assertTrue(InventoryArt.apply(meta, ModelMode.ITEM_MODEL, art.id, item));
            verify(meta).setItemModel(new org.bukkit.NamespacedKey("ironroost", art.path()));
            assertNotNull(pack.get("assets/ironroost/items/" + art.path() + ".json"));
        }
        var custom = mock(ItemMeta.class);
        assertFalse(InventoryArt.apply(custom, ModelMode.CUSTOM_MODEL_DATA, "ammo/custom", Material.GOLD_NUGGET));
        assertFalse(InventoryArt.apply(custom, null, "ammo/rifle-round", Material.GOLD_NUGGET));
        verifyNoInteractions(custom);
    }

    @Test
    void bundledDronesShowTheirModelOnAPlainPlayerHead() {
        var pack = files("modern", ModelMode.ITEM_MODEL);
        var heads = new String(files("modern", ModelMode.CUSTOM_MODEL_DATA).get("assets/minecraft/items/player_head.json"),
                StandardCharsets.UTF_8);
        for (String id : List.of("faf_missile", "healing", "laser", "machine_gun", "mortar", "shield_generator")) {
            var meta = mock(ItemMeta.class);
            var cmd = mock(CustomModelDataComponent.class);
            when(meta.getCustomModelDataComponent()).thenReturn(cmd);
            assertTrue(InventoryArt.apply(meta, ModelMode.CUSTOM_MODEL_DATA, "drone/" + id, Material.PLAYER_HEAD));
            verify(cmd).setStrings(List.of("ironroost:drone/" + id));
            assertTrue(InventoryArt.apply(meta, ModelMode.ITEM_MODEL, "drone/" + id, Material.PLAYER_HEAD));
            verify(meta).setItemModel(new org.bukkit.NamespacedKey("ironroost", "drone/" + id));
            assertNotNull(pack.get("assets/ironroost/items/drone/" + id + ".json"), id);
            assertTrue(heads.contains("ironroost:drone/" + id), id);
        }
        var other = mock(ItemMeta.class);
        assertFalse(InventoryArt.apply(other, ModelMode.ITEM_MODEL, "drone/flamethrower", Material.PLAYER_HEAD), "a custom type");
        assertFalse(InventoryArt.apply(other, ModelMode.ITEM_MODEL, "drone/laser", Material.IRON_BLOCK), "another head material");
        verifyNoInteractions(other);
    }
}
