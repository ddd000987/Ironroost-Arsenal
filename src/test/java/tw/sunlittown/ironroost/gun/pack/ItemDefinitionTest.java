package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** G04R: the item definitions of both model modes are valid JSON, fall back to vanilla and don't bob the hand. */
class ItemDefinitionTest {

    static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void customModelDataSelectsByTheGunsStringAndFallsBackToTheVanillaModel() {
        Map<String, String> files = ItemDefinitions.files(ModelMode.CUSTOM_MODEL_DATA, PackModel.BUILT_IN);
        assertEquals(Set.of("assets/minecraft/items/feather.json"), files.keySet());
        JsonObject def = json(files.get("assets/minecraft/items/feather.json"));
        assertFalse(def.get("hand_animation_on_swap").getAsBoolean(), "R3: no hand bob when a shot rewrites the item");
        JsonObject model = def.getAsJsonObject("model");
        assertEquals("minecraft:select", model.get("type").getAsString());
        assertEquals("minecraft:custom_model_data", model.get("property").getAsString());
        assertEquals(0, model.get("index").getAsInt());
        JsonObject fallback = model.getAsJsonObject("fallback");
        assertEquals("minecraft:model", fallback.get("type").getAsString());
        assertEquals("minecraft:item/feather", fallback.get("model").getAsString(), "players' other feathers look like feathers");
        JsonArray cases = model.getAsJsonArray("cases");
        assertEquals(6, cases.size());
        for (var c : cases) {
            JsonObject o = c.getAsJsonObject();
            String when = o.get("when").getAsString();
            String gun = when.substring("ironroost:".length());
            assertEquals(ModelMode.customModelData(gun), when, "the same string G01 writes on the item");
            assertEquals("ironroost:item/gun/" + gun, o.getAsJsonObject("model").get("model").getAsString());
        }
    }

    @Test
    void eachBaseItemGetsItsOwnDefinition() {
        Map<String, String> files = ItemDefinitions.files(ModelMode.CUSTOM_MODEL_DATA,
                List.of(new PackModel("rifle", "feather"), new PackModel("pistol", "stick"), new PackModel("smg", "stick")));
        assertEquals(Set.of("assets/minecraft/items/feather.json", "assets/minecraft/items/stick.json"), files.keySet());
        JsonObject stick = json(files.get("assets/minecraft/items/stick.json")).getAsJsonObject("model");
        assertEquals(2, stick.getAsJsonArray("cases").size());
        assertEquals("minecraft:item/stick", stick.getAsJsonObject("fallback").get("model").getAsString());
    }

    @Test
    void itemModelModeGivesEachGunAFileInIronroostsNamespace() {
        Map<String, String> files = ItemDefinitions.files(ModelMode.ITEM_MODEL, PackModel.BUILT_IN);
        assertEquals(6, files.size());
        for (PackModel m : PackModel.BUILT_IN) {
            // the item_model component ironroost:gun/<model> is looked up at assets/ironroost/items/gun/<model>.json
            assertEquals(ModelMode.NAMESPACE + ":" + ModelMode.itemModelPath(m.model()), m.itemModel());
            JsonObject def = json(files.get("assets/ironroost/items/gun/" + m.model() + ".json"));
            assertFalse(def.get("hand_animation_on_swap").getAsBoolean());
            assertEquals("ironroost:item/gun/" + m.model(), def.getAsJsonObject("model").get("model").getAsString());
        }
    }

    @Test
    void quotesInNamesAreEscaped() {
        assertEquals("\"a\\\"b\\\\c\"", ItemDefinitions.json("a\"b\\c"));
    }

    @Test
    void everyBuiltInModelPointsAtABuiltInTexture() {
        Map<String, byte[]> files = PackBuilderTest.builtIn();
        for (PackModel m : PackModel.BUILT_IN) {
            JsonObject model = json(new String(files.get(m.modelFile()), StandardCharsets.UTF_8));
            for (var e : model.getAsJsonObject("textures").entrySet()) {
                String tex = e.getValue().getAsString(); // ironroost:item/gun/rifle
                String path = "assets/" + tex.replace(":", "/textures/") + ".png";
                assertTrue(files.containsKey(path), m.model() + " -> " + path);
            }
            for (var el : model.getAsJsonArray("elements")) {
                JsonObject o = el.getAsJsonObject();
                for (String k : List.of("from", "to")) {
                    for (var v : o.getAsJsonArray(k)) {
                        double d = v.getAsDouble();
                        assertTrue(d >= -16 && d <= 32, m.model() + ": the game refuses element corners outside -16..32");
                    }
                }
            }
        }
    }
}
