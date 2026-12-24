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
    void aSpearNobodyMadeAGunKeepsItsTwoLooks() {
        Map<String, String> files = ItemDefinitions.files(ModelMode.CUSTOM_MODEL_DATA,
                List.of(new PackModel("rifle", "iron_spear"), new PackModel("marksman-rifle", "iron_spear")));
        JsonObject model = json(files.get("assets/minecraft/items/iron_spear.json")).getAsJsonObject("model");
        assertEquals(2, model.getAsJsonArray("cases").size(), "two guns share it");
        JsonObject plain = model.getAsJsonObject("fallback");
        assertEquals("minecraft:display_context", plain.get("property").getAsString());
        JsonObject icon = plain.getAsJsonArray("cases").get(0).getAsJsonObject();
        assertEquals("[\"gui\",\"ground\",\"fixed\",\"on_shelf\"]", icon.get("when").toString());
        assertEquals("minecraft:item/iron_spear", icon.getAsJsonObject("model").get("model").getAsString());
        assertEquals("minecraft:item/iron_spear_in_hand", plain.getAsJsonObject("fallback").get("model").getAsString());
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

    @Test
    void aGunWithStateModelsSelectsThemByTheSecondStringAndFallsBackToItsOwnModel() {
        // G07b: the states a model has a file for, in ModelMode.STATES order; a gun without any stays a plain model
        java.util.function.Function<PackModel, List<String>> states =
                m -> m.model().equals("rifle") ? List.of("reload", "aim") : List.of();
        for (ModelMode mode : ModelMode.values()) {
            Map<String, String> files = ItemDefinitions.files(mode, List.of(new PackModel("rifle", "feather"),
                    new PackModel("pistol", "feather")), states);
            JsonObject rifle;
            JsonObject pistol;
            if (mode == ModelMode.ITEM_MODEL) {
                rifle = json(files.get("assets/ironroost/items/gun/rifle.json")).getAsJsonObject("model");
                pistol = json(files.get("assets/ironroost/items/gun/pistol.json")).getAsJsonObject("model");
                assertFalse(json(files.get("assets/ironroost/items/gun/rifle.json")).get("hand_animation_on_swap").getAsBoolean());
            } else {
                JsonArray cases = json(files.get("assets/minecraft/items/feather.json")).getAsJsonObject("model").getAsJsonArray("cases");
                pistol = cases.get(0).getAsJsonObject().getAsJsonObject("model");
                rifle = cases.get(1).getAsJsonObject().getAsJsonObject("model");
            }
            assertEquals("minecraft:model", pistol.get("type").getAsString(), mode + ": no states, a plain model");
            assertEquals("minecraft:select", rifle.get("type").getAsString(), mode.key());
            assertEquals("minecraft:custom_model_data", rifle.get("property").getAsString());
            assertEquals(1, rifle.get("index").getAsInt(), "the state is the second string");
            JsonArray cases = rifle.getAsJsonArray("cases");
            assertEquals(2, cases.size());
            assertEquals("reload", cases.get(0).getAsJsonObject().get("when").getAsString());
            assertEquals("ironroost:item/gun/rifle_reload", cases.get(0).getAsJsonObject().getAsJsonObject("model").get("model").getAsString());
            assertEquals("aim", cases.get(1).getAsJsonObject().get("when").getAsString());
            assertEquals("ironroost:item/gun/rifle", rifle.getAsJsonObject("fallback").get("model").getAsString(),
                    "without a state string the gun's own model");
        }
    }

    @Test
    void thePackOffersTheStateModelsItHasFilesForTheOwnersOverridesToo() {
        Map<String, byte[]> builtIn = PackBuilder.builtIn(ItemDefinitionTest.class.getClassLoader()::getResourceAsStream);
        Map<String, byte[]> overrides = Map.of("assets/ironroost/models/item/gun/grenade_sprint.json",
                "{\"parent\": \"ironroost:item/gun/grenade\"}".getBytes(StandardCharsets.UTF_8));
        List<PackModel> models = List.of(new PackModel("grenade", "fire_charge"),
                new PackModel("pistol", "stone_hoe"));
        PackBuilder.Result plain = PackBuilder.build(builtIn, Map.of(), PackSettings.defaults(), ModelMode.ITEM_MODEL, models);
        String pistol = text(plain, "assets/ironroost/items/gun/pistol.json");
        assertFalse(text(plain, "assets/ironroost/items/gun/grenade.json").contains("\"index\": 1"), "a grenade has none");
        for (String state : ModelMode.STATES) {
            assertTrue(pistol.contains("ironroost:item/gun/pistol_" + state), state);
        }
        PackBuilder.Result owned = PackBuilder.build(builtIn, overrides, PackSettings.defaults(), ModelMode.ITEM_MODEL, models);
        assertTrue(text(owned, "assets/ironroost/items/gun/grenade.json").contains("ironroost:item/gun/grenade_sprint"),
                "a state model the owner adds in overrides/ is used without any change to the plugin");
    }

    private static String text(PackBuilder.Result r, String path) {
        return new String(r.entries().get(path), StandardCharsets.UTF_8);
    }
}
