package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Building and handing out the pack safely: the overrides folder must not pull files from outside it into a pack anyone can
 * download, a client's join address is cleaned before it goes into a download address, the built-in models are valid
 * block-element models, and the pack format is the one 26.4 and 26.4.1 use.
 */
class PackSafetyTest {

    @TempDir
    Path dir;

    // ------------------------------------------------------------------ overrides

    @Test
    void aLinkedFileInOverridesIsSkippedSoNothingOutsideTheFolderIsPacked() throws Exception {
        Path secret = Files.writeString(dir.resolve("config.yml"), "database-password: hunter2");
        Path over = dir.resolve("overrides");
        Path tex = over.resolve("assets/ironroost/textures/item/gun");
        Files.createDirectories(tex);
        try {
            Files.createSymbolicLink(tex.resolve("rifle.png"), secret);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            assumeTrue(false, "this file system can't make links");
        }
        Files.writeString(over.resolve("assets/ironroost/extra.txt"), "mine");
        List<String> warnings = new ArrayList<>();
        Map<String, byte[]> read = PackBuilder.overrides(over, warnings);
        assertEquals(List.of("assets/ironroost/extra.txt"), List.copyOf(read.keySet()));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("rifle.png") && w.contains("links")), warnings.toString());
    }

    @Test
    void aLinkedFolderInOverridesIsNotEntered() throws Exception {
        Path outside = dir.resolve("outside");
        Files.createDirectories(outside);
        Files.writeString(outside.resolve("secret.json"), "{}");
        Path over = dir.resolve("overrides");
        Files.createDirectories(over.resolve("assets"));
        try {
            Files.createSymbolicLink(over.resolve("assets/linked"), outside);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            assumeTrue(false, "this file system can't make links");
        }
        List<String> warnings = new ArrayList<>();
        assertEquals(Map.of(), PackBuilder.overrides(over, warnings));
    }

    @Test
    void anOverridesFolderThatIsItselfALinkStillWorks() throws Exception {
        Path real = dir.resolve("my-pack");
        Files.createDirectories(real.resolve("assets/ironroost"));
        Files.writeString(real.resolve("assets/ironroost/extra.txt"), "mine");
        Path over = dir.resolve("overrides");
        try {
            Files.createSymbolicLink(over, real);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            assumeTrue(false, "this file system can't make links");
        }
        assertEquals(List.of("assets/ironroost/extra.txt"), List.copyOf(PackBuilder.overrides(over, new ArrayList<>()).keySet()),
                "the owner linked the whole folder on purpose");
    }

    @Test
    void hiddenFilesAreLeftOut() throws Exception {
        Path over = dir.resolve("overrides");
        Files.createDirectories(over.resolve(".git"));
        Files.writeString(over.resolve(".git/config"), "[remote]");
        Files.createDirectories(over.resolve("assets"));
        Files.writeString(over.resolve("assets/.DS_Store"), "x");
        Files.writeString(over.resolve("assets/keep.json"), "{}");
        assertEquals(List.of("assets/keep.json"), List.copyOf(PackBuilder.overrides(over, new ArrayList<>()).keySet()));
    }

    // ------------------------------------------------------------------ join address

    @Test
    void theJoinAddressIsCleanedBeforeItBecomesADownloadAddress() {
        assertEquals("play.example.com", GunPackService.joinedHost("play.example.com"));
        assertEquals("play.example.com", GunPackService.joinedHost("play.example.com\0FML3\0"), "a mod's marker after a NUL");
        assertEquals("play.example.com", GunPackService.joinedHost("play.example.com."), "a trailing dot from a DNS record");
        assertEquals("203.0.113.7", GunPackService.joinedHost("203.0.113.7"));
        assertEquals("[2001:db8::1]", GunPackService.joinedHost("2001:db8::1"));
        assertEquals("[2001:db8::1]", GunPackService.joinedHost("[2001:db8::1]"));
        for (String bad : new String[] {null, "", " ", "evil.example/x?y", "user@evil.example", "a b", "..", "a..b",
                "-x.example", "x:y:z/w", "host#frag", "\0"}) {
            assertNull(GunPackService.joinedHost(bad), String.valueOf(bad));
        }
    }

    // ------------------------------------------------------------------ models and format

    @Test
    void theBuiltInModelsAreValidBlockElementModelsWithTheirTexturesInThePack() {
        Map<String, byte[]> files = PackBuilder.builtIn(PackSafetyTest.class.getClassLoader()::getResourceAsStream);
        int models = 0;
        int stateModels = 0;
        int withoutPower = 0;
        for (var e : files.entrySet()) {
            if (!e.getKey().startsWith("assets/ironroost/models/")) {
                continue;
            }
            models++;
            String name = e.getKey();
            JsonObject m = JsonParser.parseString(new String(e.getValue(), StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(m.get("credit").getAsString().contains("Ironroost-Arsenal"), name + " says where it comes from");
            if (name.startsWith("assets/ironroost/models/item/drone/") && name.endsWith("_off.json")) {
                withoutPower++; // the drone's own model with other pictures
                String whole = name.replace("_off.json", ".json");
                assertTrue(files.containsKey(whole), whole);
                assertEquals("ironroost:" + whole.substring("assets/ironroost/models/".length(), whole.length() - 5), m.get("parent").getAsString());
                assertFalse(m.has("elements") || m.has("display"), name + " changes nothing but the pictures");
                for (var t : m.getAsJsonObject("textures").entrySet()) {
                    assertTrue(files.containsKey("assets/ironroost/textures/" + t.getValue().getAsString().substring("ironroost:".length()) + ".png"), name);
                }
                continue;
            }
            if (m.has("parent")) {
                stateModels++;
                checkStateModel(files, name, m); // the gun's own model held another way
                continue;
            }
            JsonObject textures = m.getAsJsonObject("textures");
            for (var t : textures.entrySet()) {
                String id = t.getValue().getAsString();
                assertTrue(id.startsWith("ironroost:"), name + ": " + id + " is Ironroost-Arsenal's own texture");
                String file = "assets/ironroost/textures/" + id.substring("ironroost:".length()) + ".png";
                assertTrue(files.containsKey(file), name + " uses " + file + ", which must be in the pack");
            }
            JsonArray elements = m.getAsJsonArray("elements");
            assertFalse(elements.isEmpty(), name);
            for (JsonElement el : elements) {
                JsonObject o = el.getAsJsonObject();
                JsonArray from = o.getAsJsonArray("from");
                JsonArray to = o.getAsJsonArray("to");
                for (int i = 0; i < 3; i++) {
                    double a = from.get(i).getAsDouble();
                    double b = to.get(i).getAsDouble();
                    assertTrue(a >= -16 && b <= 32 && a <= b, name + ": an element must stay within -16..32 (" + from + " " + to + ")");
                }
                for (var face : o.getAsJsonObject("faces").entrySet()) {
                    JsonObject f = face.getValue().getAsJsonObject();
                    assertTrue(textures.has(f.get("texture").getAsString().substring(1)), name + ": face texture " + f.get("texture"));
                    for (JsonElement uv : f.getAsJsonArray("uv")) {
                        assertTrue(uv.getAsDouble() >= 0 && uv.getAsDouble() <= 16, name + ": uv " + f.get("uv"));
                    }
                }
            }
        }
        assertEquals(3 + 3 + 3 + 3 + 17 + 7 * 3 + 9 + 8 + 3 + 6 + 7 + 7 + 2, models - stateModels - withoutPower,
                "seventeen handheld models, seven turrets of three parts each, their nine moving parts, eight projectiles, three empty cases, six flashes, three barriers, three waves, three healing parts, three marks, seven drone bodies, whole and broken, and the two parts of the machine-gun drone");
        assertEquals(7, withoutPower, "every drone without power");
        assertEquals(55, stateModels, "five states for each of the eleven guns that stay in the hand");
    }

    @Test
    void thePackFormatIsTheOne26point4Uses() throws Exception {
        // 26.4 and 26.4.1 both report resource pack version 104.0 in the game's version.json
        assertEquals(104, PackSettings.DEFAULT_PACK_FORMAT);
        PackBuilder.Result r = PackBuilder.build(Map.of(), Map.of(), PackSettings.defaults(), ModelMode.CUSTOM_MODEL_DATA, List.of());
        JsonObject pack = JsonParser.parseString(new String(r.entries().get("pack.mcmeta"), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(104, pack.get("min_format").getAsInt());
        assertEquals(104, pack.get("max_format").getAsInt());
    }

    /**
     * A state model is the gun's own model by {@code parent}, with only hand poses of its own: no elements or
     * textures, the parent in the pack, and every pose within the game's limits (translation -80..80, scale up to 4).
     * The icon, ground and frame poses are the parent's, so a gun looks the same in an inventory whatever its state.
     */
    private static void checkStateModel(Map<String, byte[]> files, String name, JsonObject m) {
        String parent = m.get("parent").getAsString();
        assertTrue(parent.startsWith("ironroost:item/gun/"), name + ": " + parent);
        String parentFile = "assets/ironroost/models/" + parent.substring("ironroost:".length()) + ".json";
        assertTrue(files.containsKey(parentFile), name + ": its parent " + parentFile + " is in the pack");
        assertTrue(name.startsWith(parentFile.substring(0, parentFile.length() - ".json".length()) + "_"), name + " is named after its gun");
        assertFalse(m.has("elements") || m.has("textures"), name + " changes nothing but the poses");
        JsonObject display = m.getAsJsonObject("display");
        JsonObject parentDisplay = JsonParser.parseString(new String(files.get(parentFile), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("display");
        for (String same : new String[] {"gui", "ground", "fixed"}) {
            assertEquals(parentDisplay.get(same), display.get(same), name + ": the " + same + " pose is the gun's own");
        }
        for (JsonObject hands : List.of(display, parentDisplay)) {
            for (String view : List.of("firstperson", "thirdperson")) {
                if (hands == display && view.equals("firstperson") && name.matches(".*guided-launcher_(aim|raised)\\.json")) {
                    double[] x = List.of("_righthand", "_lefthand").stream().mapToDouble(h -> hands.getAsJsonObject(view + h)
                            .getAsJsonArray("translation").get(0).getAsDouble()).toArray();
                    assertEquals(-17.92, x[0] + x[1], 1e-6, "its sight is beside the tube, and the model isn't mirrored");
                    continue;
                }
                assertEquals(hands.get(view + "_righthand"), hands.get(view + "_lefthand"),
                        name + ": the game itself mirrors the left hand's " + view + " pose, so both have the same numbers");
            }
        }
        for (var pose : display.entrySet()) {
            JsonObject o = pose.getValue().getAsJsonObject();
            for (JsonElement t : o.getAsJsonArray("translation")) {
                assertTrue(Math.abs(t.getAsDouble()) <= 80, name + ": " + pose.getKey() + " translation");
            }
            for (JsonElement sc : o.getAsJsonArray("scale")) {
                assertTrue(sc.getAsDouble() > 0 && sc.getAsDouble() <= 4, name + ": " + pose.getKey() + " scale");
            }
        }
    }
}
