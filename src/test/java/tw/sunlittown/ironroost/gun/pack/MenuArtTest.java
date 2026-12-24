package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.gun.ModelMode;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** The menu pictures: every bundled style has them all, and other uses of the items they stand on look as before. */
class MenuArtTest {

    private static final Function<String, InputStream> JAR = MenuArtTest.class.getClassLoader()::getResourceAsStream;
    private static final Map<String, PackStyle> STYLES = PackStyle.bundled(JAR);

    private static Map<String, byte[]> pack(PackStyle style, ModelMode mode, Map<String, byte[]> overrides) {
        return PackBuilder.build(PackBuilder.builtIn(JAR, style), overrides, PackSettings.defaults(), style, Set.of(), mode,
                List.of(new PackModel("rifle", "iron_hoe")), Set.of()).entries();
    }

    private static JsonObject json(Map<String, byte[]> pack, String path) {
        assertTrue(pack.containsKey(path), path);
        return JsonParser.parseString(new String(pack.get(path), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static Set<String> marks(JsonObject definition) {
        Set<String> out = new HashSet<>();
        for (JsonElement c : definition.getAsJsonObject("model").getAsJsonArray("cases")) {
            assertTrue(out.add(c.getAsJsonObject().get("when").getAsString()), "twice: " + c);
        }
        return out;
    }

    @Test
    void everyStyleHasAPictureForEveryIcon() throws Exception {
        assertTrue(MenuArt.icons().size() > 40);
        for (PackStyle style : STYLES.values()) {
            Map<String, byte[]> pack = pack(style, ModelMode.CUSTOM_MODEL_DATA, Map.of());
            for (var e : MenuArt.icons().entrySet()) {
                String at = style.id() + " " + e.getKey();
                byte[] png = pack.get("assets/ironroost/textures/item/menu/" + e.getKey() + ".png");
                assertNotNull(png, at);
                var image = ImageIO.read(new ByteArrayInputStream(png));
                assertEquals(16, image.getWidth(), at);
                assertEquals(16, image.getHeight(), at);
                assertTrue(pack.containsKey("assets/ironroost/models/item/menu/" + e.getKey() + ".json"), at);
                Set<String> marks = marks(json(pack, "assets/minecraft/items/" + e.getValue() + ".json"));
                assertTrue(marks.contains("ironroost:menu/" + e.getKey()) && marks.contains("ironroost:menu/" + e.getKey() + "_on"), at);
            }
        }
    }

    @Test
    void theItemsKeepTheirOwnLookEverywhereElse() {
        PackStyle style = STYLES.get(PackStyle.DEFAULT);
        Map<String, byte[]> pack = pack(style, ModelMode.CUSTOM_MODEL_DATA, Map.of());
        for (String item : MenuArt.icons().values()) {
            assertNotNull(MenuArt.vanilla(item), item + " needs its look in menu-items.json");
        }
        assertEquals("{\"type\":\"minecraft:model\",\"model\":\"minecraft:block/anvil\"}",
                json(pack, "assets/minecraft/items/anvil.json").getAsJsonObject("model").get("fallback").toString());
        assertEquals("minecraft:condition", json(pack, "assets/minecraft/items/shield.json").getAsJsonObject("model")
                .getAsJsonObject("fallback").get("type").getAsString());
        // definitions the pack already had keep their cases and get the menu's
        Set<String> heads = marks(json(pack, "assets/minecraft/items/player_head.json"));
        assertTrue(heads.containsAll(Set.of("ironroost:drone/laser", "ironroost:menu/players")), heads.toString());
        Set<String> dispenser = marks(json(pack, "assets/minecraft/items/dispenser.json"));
        assertTrue(dispenser.containsAll(Set.of("ironroost:turret/siege", "ironroost:menu/turrets")), dispenser.toString());
        // a gun and an ammo kind on an item a button also uses
        Set<String> hoe = marks(json(pack, "assets/minecraft/items/iron_hoe.json"));
        assertTrue(hoe.containsAll(Set.of("ironroost:rifle", "ironroost:menu/guns")), hoe.toString());
        assertTrue(marks(json(pack, "assets/minecraft/items/gray_dye.json"))
                .containsAll(Set.of("ironroost:gear/ammo/heavy-shell", "ironroost:menu/inactive")));
    }

    @Test
    void theOwnersDefinitionOfAnItemIsLeftAlone() {
        byte[] own = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/apple\"}}".getBytes(StandardCharsets.UTF_8);
        String path = "assets/minecraft/items/player_head.json";
        assertArrayEquals(own, pack(STYLES.get(PackStyle.DEFAULT), ModelMode.CUSTOM_MODEL_DATA, Map.of(path, own)).get(path));
    }

    @Test
    void itemModelModeHasADefinitionForEveryMark() {
        Map<String, byte[]> pack = pack(STYLES.get(PackStyle.DEFAULT), ModelMode.ITEM_MODEL, Map.of());
        for (String icon : MenuArt.icons().keySet()) {
            json(pack, "assets/ironroost/items/menu/" + icon + ".json");
            json(pack, "assets/ironroost/items/menu/" + icon + "_on.json");
        }
        json(pack, "assets/ironroost/items/menu/blank.json");
        assertFalse(pack.containsKey("assets/minecraft/items/anvil.json"));
    }

    @Test
    void aPackWithoutPicturesChangesNothing() {
        Map<String, byte[]> pack = PackBuilder.build(Map.of(), Map.of(), PackSettings.defaults(), STYLES.get(PackStyle.DEFAULT),
                Set.of(), ModelMode.CUSTOM_MODEL_DATA, List.of(), Set.of()).entries();
        assertEquals(Set.of("pack.mcmeta"), pack.keySet());
    }

    /** The key in the page's title becomes the background's character, moved over the window and back again. */
    @Test
    void everyBackgroundIsInTheFontAndInBothLanguages() throws Exception {
        YamlConfiguration menus = YamlConfiguration.loadConfiguration(new InputStreamReader(JAR.apply("menus.yml"), StandardCharsets.UTF_8));
        for (PackStyle style : STYLES.values()) {
            Map<String, byte[]> pack = pack(style, ModelMode.CUSTOM_MODEL_DATA, Map.of());
            JsonArray providers = json(pack, "assets/ironroost/font/menu.json").getAsJsonArray("providers");
            JsonObject advances = providers.get(0).getAsJsonObject().getAsJsonObject("advances");
            for (String page : menus.getKeys(false)) {
                if (page.equals("icons")) {
                    continue;
                }
                String kind = menus.getString(page + ".background");
                int height = 114 + 18 * menus.getInt(page + ".rows");
                for (String code : List.of("en_us", "zh_tw")) {
                    String text = json(pack, "assets/ironroost/lang/" + code + ".json").get("ironroost.menu.background." + kind).getAsString();
                    assertEquals(3, text.length(), page);
                    int moved = 0;
                    for (char c : text.toCharArray()) {
                        if (advances.has(String.valueOf(c))) {
                            moved += advances.get(String.valueOf(c)).getAsInt();
                            continue;
                        }
                        JsonObject glyph = null;
                        for (JsonElement p : providers) {
                            if (p.getAsJsonObject().has("chars") && p.getAsJsonObject().getAsJsonArray("chars").get(0).getAsString().equals(String.valueOf(c))) {
                                glyph = p.getAsJsonObject();
                            }
                        }
                        assertNotNull(glyph, page);
                        var image = ImageIO.read(new ByteArrayInputStream(pack.get("assets/ironroost/textures/"
                                + glyph.get("file").getAsString().substring("ironroost:".length()))));
                        assertEquals(176, image.getWidth(), page);
                        assertEquals(height, image.getHeight(), page);
                        assertEquals(height, glyph.get("height").getAsInt(), page);
                        assertTrue((image.getRGB(175, 100) >>> 24) != 0, "the last column is drawn, so the character is 177 wide");
                        moved += 177;
                    }
                    assertEquals(0, moved, page + ": the title starts where it always does");
                }
            }
        }
    }
}
