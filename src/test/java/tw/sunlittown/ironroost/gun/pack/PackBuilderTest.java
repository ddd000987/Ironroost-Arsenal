package tw.sunlittown.ironroost.gun.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/** The pack is built the same way every time, server owners' files win, and a missing model is reported. */
class PackBuilderTest {

    @TempDir
    Path dir;

    static Map<String, byte[]> builtIn() {
        return PackBuilder.builtIn(PackBuilderTest.class.getClassLoader()::getResourceAsStream);
    }

    static PackBuilder.Result build(Map<String, byte[]> overrides, List<PackModel> models) {
        return PackBuilder.build(builtIn(), overrides, PackSettings.defaults(), ModelMode.CUSTOM_MODEL_DATA, models);
    }

    static Map<String, byte[]> unzip(byte[] zip) throws Exception {
        Map<String, byte[]> out = new TreeMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                out.put(e.getName(), in.readAllBytes());
            }
        }
        return out;
    }

    static List<ZipEntry> entries(byte[] zip) throws Exception {
        List<ZipEntry> out = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                out.add(e);
            }
        }
        return out;
    }

    @Test
    void anyOtherContentGivesAnotherZip() {
        String path = "assets/ironroost/textures/item/gun/rifle.png";
        PackBuilder.Result a = build(Map.of(path, new byte[] {1, 2, 3}), PackModel.BUILT_IN);
        PackBuilder.Result b = build(Map.of(path, new byte[] {1, 2, 4}), PackModel.BUILT_IN);
        assertNotEquals(a.sha1Hex(), b.sha1Hex(), "same names and lengths, another byte");
        assertArrayEquals(b.bytes(), PackBuilder.zip(b.entries()));
    }

    @Test
    void theSameFilesGiveTheSameZipAndSha1() throws Exception {
        PackBuilder.Result a = build(Map.of(), PackModel.BUILT_IN);
        PackBuilder.Result b = build(Map.of(), new ArrayList<>(PackModel.BUILT_IN).reversed());
        assertArrayEquals(a.bytes(), b.bytes(), "the order the guns come in changes nothing");
        assertArrayEquals(a.bytes(), PackBuilder.zip(a.entries()), "zipped again, not the one made before");
        assertEquals(a.sha1Hex(), b.sha1Hex());
        assertEquals(40, a.sha1Hex().length());
        Path zip = dir.resolve("resourcepack").resolve(PackBuilder.zipName("modern"));
        assertTrue(PackBuilder.write(zip, a.bytes()));
        long written = Files.getLastModifiedTime(zip).toMillis();
        assertFalse(PackBuilder.write(zip, b.bytes()), "the same content is not written again");
        assertEquals(written, Files.getLastModifiedTime(zip).toMillis());
        assertArrayEquals(a.bytes(), Files.readAllBytes(zip));
        assertFalse(Files.exists(zip.resolveSibling(PackBuilder.zipName("modern") + ".tmp")));
    }

    @Test
    void entriesAreSortedWithOneFixedTime() throws Exception {
        List<ZipEntry> list = entries(build(Map.of(), PackModel.BUILT_IN).bytes());
        List<String> names = list.stream().map(ZipEntry::getName).toList();
        assertEquals(names.stream().sorted().toList(), names);
        for (ZipEntry e : list) {
            assertEquals(PackBuilder.ENTRY_TIME, e.getTimeLocal(), e.getName());
        }
    }

    @Test
    void theZipHasTheBuiltInFilesTheDefinitionsAndPackMcmeta() throws Exception {
        Map<String, byte[]> files = unzip(build(Map.of(), PackModel.BUILT_IN).bytes());
        for (String gun : List.of("rifle", "pistol", "smg", "shotgun", "sniper", "lmg")) {
            assertTrue(files.containsKey("assets/ironroost/models/item/gun/" + gun + ".json"), gun);
            assertTrue(files.containsKey("assets/ironroost/textures/item/gun/" + gun + ".png"), gun);
        }
        assertTrue(files.containsKey("assets/ironroost/sounds.json"));
        assertTrue(files.containsKey("CREDITS.md"), "the credits travel with the pack");
        assertTrue(files.containsKey("assets/minecraft/items/feather.json"));
        assertFalse(files.containsKey("index.txt"), "the jar's file list is not part of the pack");
        String mcmeta = new String(files.get("pack.mcmeta"), StandardCharsets.UTF_8);
        assertTrue(mcmeta.contains("\"pack_format\": 104") && mcmeta.contains("\"min_format\": 104")
                && mcmeta.contains("\"max_format\": 104"), mcmeta);
    }

    /** Without "replace" the game mixes the shots of two packs with the same event, such as the player's and the server's. */
    @Test
    void theSoundsReplaceThoseOfThePacksBelow() throws Exception {
        String path = "assets/ironroost/sounds.json";
        for (PackStyle style : PackStyle.bundled(getClass().getClassLoader()::getResourceAsStream).values()) {
            Map<String, byte[]> own = PackBuilder.builtIn(getClass().getClassLoader()::getResourceAsStream, style);
            var before = com.google.gson.JsonParser.parseString(new String(own.get(path), StandardCharsets.UTF_8)).getAsJsonObject();
            var after = com.google.gson.JsonParser.parseString(new String(PackBuilder.build(own, Map.of(), PackSettings.defaults(),
                    ModelMode.CUSTOM_MODEL_DATA, PackModel.BUILT_IN).entries().get(path), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(before.keySet(), after.keySet());
            for (String event : after.keySet()) {
                assertTrue(after.getAsJsonObject(event).get("replace").getAsBoolean(), style.id() + " " + event);
                assertEquals(before.getAsJsonObject(event).get("sounds"), after.getAsJsonObject(event).get("sounds"), event);
            }
        }
    }

    @Test
    void anOwnersSoundsKeepWhatTheySayAndABrokenFileStaysAsItIs() throws Exception {
        String path = "assets/ironroost/sounds.json";
        Map<String, byte[]> own = build(Map.of(path, "{\"a\":{\"replace\":false,\"sounds\":[]},\"b\":{\"sounds\":[]}}"
                .getBytes(StandardCharsets.UTF_8)), PackModel.BUILT_IN).entries();
        assertEquals("{\"a\":{\"replace\":false,\"sounds\":[]},\"b\":{\"sounds\":[],\"replace\":true}}",
                new String(own.get(path), StandardCharsets.UTF_8));
        for (String broken : List.of("{oops", "[]", "")) {
            byte[] bytes = broken.getBytes(StandardCharsets.UTF_8);
            assertArrayEquals(bytes, build(Map.of(path, bytes), PackModel.BUILT_IN).entries().get(path), broken);
        }
    }

    @Test
    void thePackFormatComesFromTheSettings() throws Exception {
        PackSettings d = PackSettings.defaults();
        PackSettings s = new PackSettings(true, d.delivery(), "", d.bind(), d.port(), "", false, 20, 99, false);
        Map<String, byte[]> files = unzip(PackBuilder.build(builtIn(), Map.of(), s, ModelMode.CUSTOM_MODEL_DATA, PackModel.BUILT_IN).bytes());
        assertTrue(new String(files.get("pack.mcmeta"), StandardCharsets.UTF_8).contains("\"max_format\": 99"));
    }

    @Test
    void overridesReplaceBuiltInFilesAndAddNewOnes() throws Exception {
        Path over = dir.resolve("overrides");
        Path tex = over.resolve("assets/ironroost/textures/item/gun/rifle.png");
        Files.createDirectories(tex.getParent());
        Files.write(tex, new byte[] {1, 2, 3});
        Path extra = over.resolve("assets/ironroost/models/item/gun/laser.json");
        Files.createDirectories(extra.getParent());
        Files.writeString(extra, "{}");
        Files.writeString(over.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":1}}");
        List<String> warnings = new ArrayList<>();
        Map<String, byte[]> read = PackBuilder.overrides(over, warnings);
        assertEquals(List.of(), warnings);
        List<PackModel> models = new ArrayList<>(PackModel.BUILT_IN);
        models.add(new PackModel("laser", "feather"));
        PackBuilder.Result r = build(read, models);
        Map<String, byte[]> files = unzip(r.bytes());
        assertArrayEquals(new byte[] {1, 2, 3}, files.get("assets/ironroost/textures/item/gun/rifle.png"));
        assertEquals("{}", new String(files.get("assets/ironroost/models/item/gun/laser.json"), StandardCharsets.UTF_8));
        assertEquals("{\"pack\":{\"pack_format\":1}}", new String(files.get("pack.mcmeta"), StandardCharsets.UTF_8),
                "the owner's pack.mcmeta wins");
        assertTrue(new String(files.get("assets/minecraft/items/feather.json"), StandardCharsets.UTF_8).contains("ironroost:laser"),
                "a model added in overrides gets its case");
        assertNotEquals(build(Map.of(), PackModel.BUILT_IN).sha1Hex(), r.sha1Hex());
    }

    @Test
    void anOverriddenItemDefinitionIsKept() throws Exception {
        byte[] mine = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/feather\"}}".getBytes(StandardCharsets.UTF_8);
        Map<String, byte[]> files = unzip(build(Map.of("assets/minecraft/items/feather.json", mine), PackModel.BUILT_IN).bytes());
        assertArrayEquals(mine, files.get("assets/minecraft/items/feather.json"));
    }

    @Test
    void noOverridesFolderIsFine() {
        List<String> warnings = new ArrayList<>();
        assertEquals(Map.of(), PackBuilder.overrides(dir.resolve("nothing-here"), warnings));
        assertEquals(List.of(), warnings);
    }

    @Test
    void aGunWithoutAModelFileIsWarnedAboutAndKeepsItsPlainLook() throws Exception {
        List<PackModel> models = List.of(new PackModel("rifle", "feather"), new PackModel("railgun", "feather"),
                new PackModel("railgun", "feather"));
        PackBuilder.Result r = build(Map.of(), models);
        assertEquals(1, r.warnings().size(), "one warning per missing model, not per gun: " + r.warnings());
        assertTrue(r.warnings().get(0).contains("railgun") && r.warnings().get(0).contains("overrides"), r.warnings().get(0));
        assertEquals(List.of(new PackModel("rifle", "feather")), r.models());
        String feather = new String(unzip(r.bytes()).get("assets/minecraft/items/feather.json"), StandardCharsets.UTF_8);
        assertFalse(feather.contains("railgun"), "no case pointing at a model that isn't there (that would be the missing-model cube)");
        assertTrue(feather.contains("ironroost:rifle"));
    }

    @Test
    void badModelIdsAndBaseItemsAreWarnedAbout() {
        PackBuilder.Result r = build(Map.of(), List.of(new PackModel("Rifle!", "feather"), new PackModel("pistol", "not an item"),
                new PackModel("smg", "minecraft:feather"), new PackModel("", "feather")));
        assertEquals(2, r.warnings().size(), r.warnings().toString());
        assertEquals(List.of(new PackModel("smg", "feather")), r.models(), "the namespace is dropped, an empty model is no model");
    }

    @Test
    void gunsOnSeveralBaseItemsGetADefinitionEachWithoutAWarning() throws Exception {
        // each gun type has its own base item on purpose (players without the pack can tell them apart), so
        // several base items are expected and no longer warned about
        PackBuilder.Result r = build(Map.of(), List.of(new PackModel("rifle", "feather"), new PackModel("pistol", "stick")));
        assertTrue(r.warnings().isEmpty(), r.warnings().toString());
        Map<String, byte[]> files = unzip(r.bytes());
        assertTrue(files.containsKey("assets/minecraft/items/feather.json"));
        assertTrue(files.containsKey("assets/minecraft/items/stick.json"));
    }

    @Test
    void theItemModelModeTouchesNoVanillaItem() throws Exception {
        Map<String, byte[]> files = unzip(PackBuilder.build(builtIn(), Map.of(), PackSettings.defaults(), ModelMode.ITEM_MODEL,
                PackModel.BUILT_IN).bytes());
        assertTrue(files.keySet().stream().noneMatch(k -> k.startsWith("assets/minecraft/")), files.keySet().toString());
        assertTrue(files.containsKey("assets/ironroost/items/gun/rifle.json"));
    }

    @Test
    void anUnreadableOverridePathIsSkipped() throws Exception {
        Path over = dir.resolve("overrides");
        Files.createDirectories(over);
        Files.writeString(over.resolve("bad name.txt"), "x");
        List<String> warnings = new ArrayList<>();
        assertEquals(Map.of(), PackBuilder.overrides(over, warnings));
        assertEquals(1, warnings.size());
    }
}
