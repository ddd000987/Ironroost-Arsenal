package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import tw.sunlittown.turrets.platform.ProjectileLook;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Built-in resource pack validation: every file is listed in {@code index.txt} and {@code CREDITS.md},
 * packaged audio under {@code assets/ironroost/sounds/} is mono Ogg Vorbis, {@code sounds.json} resolves
 * {@code ironroost:} file entries to OGG while allowing vanilla {@code minecraft:} events, textures are valid
 * PNGs, and unit item definitions map all 5 turret and 6 drone models with existing models and textures.
 */
class AssetCreditsTest {

    static final Path ROOT = Path.of("src/main/resources/resourcepack");

    private static final List<String> TURRET_IDS = List.of("rapid", "machine_gun", "rivet", "anti_air", "healing", "freeze", "siege");
    private static final List<String> DRONE_IDS = List.of(
            "faf_missile", "healing", "laser", "machine_gun", "mortar", "rivet", "shield_generator");

    static List<String> files() throws Exception {
        try (Stream<Path> walk = Files.walk(ROOT)) {
            return walk.filter(Files::isRegularFile).map(f -> ROOT.relativize(f).toString().replace('\\', '/'))
                    .filter(f -> !f.equals("index.txt")).sorted().toList();
        }
    }

    @Test
    void theIndexListsExactlyTheFilesInTheFolder() throws Exception {
        List<String> index = new ArrayList<>();
        for (String line : Files.readAllLines(ROOT.resolve("index.txt"))) {
            if (!line.isBlank() && !line.startsWith("#")) {
                index.add(line.trim());
            }
        }
        assertEquals(files(), index.stream().sorted().toList(), "index.txt must list every file in resourcepack/ (and nothing else)");
    }

    @Test
    void everyAssetIsInTheCredits() throws Exception {
        String credits = Files.readString(ROOT.resolve("CREDITS.md"));
        List<String> missing = new ArrayList<>();
        for (String f : files()) {
            if (!f.equals("CREDITS.md") && !credits.contains("`" + f + "`")) {
                missing.add(f);
            }
        }
        assertEquals(List.of(), missing, "add a row to resourcepack/CREDITS.md for each new file (source and license)");
        assertTrue(credits.contains("GPL-3.0-or-later"));
        assertTrue(credits.contains("Third-party files"));
    }

    @Test
    void packagedAudioIsMonoOggVorbisAndOnlyPngTextures() throws Exception {
        List<String> oggFiles = new ArrayList<>();
        for (String f : files()) {
            String lower = f.toLowerCase(Locale.ROOT);
            assertFalse(lower.endsWith(".wav") || lower.endsWith(".mp3"),
                    f + ": packaged audio must be mono Ogg Vorbis (.ogg), not wav/mp3");
            if (lower.endsWith(".ogg")) {
                assertTrue(f.startsWith("assets/ironroost/sounds/"),
                        f + ": .ogg files must live under assets/ironroost/sounds/");
                oggFiles.add(f);
            }
            if (f.startsWith("assets/ironroost/sounds/")) {
                assertTrue(lower.endsWith(".ogg"),
                        f + ": only .ogg files are allowed under assets/ironroost/sounds/");
            }
            if (f.contains("/textures/")) {
                assertTrue(lower.endsWith(".png") || lower.endsWith(".png.mcmeta")
                        && Files.isRegularFile(ROOT.resolve(f.substring(0, f.length() - ".mcmeta".length()))), f);
            }
        }
        assertFalse(oggFiles.isEmpty(), "expected packaged mono Ogg Vorbis files under assets/ironroost/sounds/");
        for (String f : oggFiles) {
            assertMonoOggVorbis(f, Files.readAllBytes(ROOT.resolve(f)));
        }
    }

    @Test
    void texturesAreRealSmallPngs() throws Exception {
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
        for (String f : files()) {
            if (!f.endsWith(".png")) {
                continue;
            }
            byte[] b = Files.readAllBytes(ROOT.resolve(f));
            assertArrayEquals(signature, Arrays.copyOf(b, 8), f);
            ByteBuffer header = ByteBuffer.wrap(b, 16, 8);
            int w = header.getInt();
            int h = header.getInt();
            if (f.contains("/gui/menu/")) { // a menu background is as large as the game's chest window
                assertTrue(w == 176 && (h == 222 || h == 168), f + " is " + w + "x" + h);
                continue;
            }
            if (f.contains("/textures/misc/")) { // stretched over the whole screen
                assertTrue(w * 9 == h * 16 && w <= 1024, f + " is " + w + "x" + h);
                continue;
            }
            boolean turret = f.contains("/turret/"); // one painted sheet for the three models of a large turret
            if (f.matches(".*/heal_(beam|ring)\\.png")) { // up to five blocks wide, and the frames of a beam
                assertTrue(w == 64 && h == (f.contains("beam") ? 128 : 64), f + " is " + w + "x" + h);
                continue;
            }
            boolean wave = f.matches(".*/wave_\\d\\.png"); // shown twenty blocks wide
            assertTrue((turret ? w == 256 : wave ? w == 128 : w == 16 || w == 32) && w == h, f + " is " + w + "x" + h);
        }
    }

    @Test
    void soundsResolveIronroostFilesToOggAndAllowVanillaEvents() throws Exception {
        JsonObject sounds = JsonParser.parseString(Files.readString(ROOT.resolve("assets/ironroost/sounds.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        for (var e : sounds.entrySet()) {
            JsonArray entries = e.getValue().getAsJsonObject().getAsJsonArray("sounds");
            assertNotNull(entries, e.getKey() + ": missing sounds array");
            assertFalse(entries.isEmpty(), e.getKey() + ": empty sounds array");
            for (JsonElement s : entries) {
                String type;
                String name;
                if (s.isJsonPrimitive()) {
                    type = "file";
                    name = s.getAsString();
                } else {
                    JsonObject o = s.getAsJsonObject();
                    type = o.has("type") ? o.get("type").getAsString() : "file";
                    name = o.get("name").getAsString();
                }
                if ("event".equals(type)) {
                    assertTrue(name.startsWith("minecraft:"),
                            e.getKey() + ": event sound must reference a vanilla minecraft: event, got " + name);
                } else if ("file".equals(type)) {
                    assertTrue(name.startsWith("ironroost:"),
                            e.getKey() + ": file sound must use the ironroost: namespace, got " + name);
                    String soundPath = name.substring("ironroost:".length());
                    assertFalse(soundPath.isBlank() || soundPath.startsWith("/") || soundPath.contains("..")
                                    || soundPath.endsWith(".ogg"),
                            e.getKey() + ": invalid ironroost sound path " + name);
                    Path ogg = ROOT.resolve("assets/ironroost/sounds/" + soundPath + ".ogg");
                    assertTrue(Files.isRegularFile(ogg),
                            e.getKey() + ": missing OGG file assets/ironroost/sounds/" + soundPath + ".ogg");
                } else {
                    fail(e.getKey() + ": unsupported sound type '" + type + "'");
                }
            }
        }
        for (String gun : List.of("rifle", "pistol", "smg", "shotgun", "sniper", "lmg")) {
            for (String fx : List.of("shoot", "reload-start", "reload-finish", "empty")) {
                assertTrue(sounds.has("gun." + gun + "." + fx), gun + "." + fx);
            }
        }
    }

    @Test
    void unitItemDefinitionsMapAllModelsWithExistingModelsAndTextures() throws Exception {
        Map<String, Map<String, String>> expectedByItem = new LinkedHashMap<>();
        expectedByItem.put("crossbow", Map.of("ironroost:turret/rapid", "ironroost:item/turret/rapid",
                "ironroost:turret/machine_gun", "ironroost:item/turret/machine_gun",
                "ironroost:turret/rivet", "ironroost:item/turret/rivet"));
        Map<String, String> onAir = new LinkedHashMap<>(); // the barrels that move on their own
        for (String part : List.of("rapid_left", "rapid_right", "machine_gun_rotor", "anti_air_rotor", "anti_air_radar",
                "anti_air_missile_1", "anti_air_missile_2", "anti_air_missile_3", "anti_air_missile_4")) {
            onAir.put("ironroost:turret/" + part, "ironroost:item/turret/" + part);
        }
        for (String flying : List.of("casing_rifle", "casing_light", "casing_heavy", "flash_1", "flash_2",
                "flash_3", "flash_4", "flash_5", "flash_6", "barrier_1", "barrier_2", "barrier_3", "wave_1", "wave_2", "wave_3", "heal_beam",
                "heal_ring", "heal_plus", "mark_harm", "mark_heal", "mark_shield")) {
            onAir.put("ironroost:projectile/" + flying, "ironroost:item/projectile/" + flying);
        }
        onAir.put("ironroost:drone/machine_gun_rotor", "ironroost:item/drone/machine_gun_rotor");
        expectedByItem.put("air", onAir);
        expectedByItem.put("golden_apple", Map.of("ironroost:turret/healing", "ironroost:item/turret/healing"));
        Map<String, String> onBlueIce = new LinkedHashMap<>(); // the freeze head and what every turret stands on
        onBlueIce.put("ironroost:turret/freeze", "ironroost:item/turret/freeze");
        for (String id : TURRET_IDS) {
            onBlueIce.put("ironroost:turret/" + id + "_base", "ironroost:item/turret/" + id + "_base");
            onBlueIce.put("ironroost:turret/" + id + "_shell", "ironroost:item/turret/" + id + "_shell");
        }
        expectedByItem.put("blue_ice", onBlueIce);
        for (ProjectileLook look : ProjectileLook.values()) {
            expectedByItem.computeIfAbsent(look.item(), item -> new LinkedHashMap<>())
                    .put(look.mark(), look.mark().replace("ironroost:", "ironroost:item/"));
        }
        expectedByItem.put("dispenser", Map.of("ironroost:turret/siege", "ironroost:item/turret/siege",
                "ironroost:turret/anti_air", "ironroost:item/turret/anti_air"));

        Map<String, String> expectedDrones = new LinkedHashMap<>();
        for (String id : DRONE_IDS) {
            expectedDrones.put("ironroost:drone/" + id, "ironroost:item/drone/" + id);
            expectedDrones.put("ironroost:drone/" + id + "_broken", "ironroost:item/drone/" + id + "_broken");
        }
        expectedDrones.put("ironroost:drone/machine_gun_body", "ironroost:item/drone/machine_gun_body");
        for (String id : DRONE_IDS) { // without power, as they are shown in the world
            String off = "drone/" + (id.equals("machine_gun") ? "machine_gun_body" : id) + "_off";
            expectedDrones.put("ironroost:" + off, "ironroost:item/" + off);
        }
        expectedByItem.put("player_head", expectedDrones);

        Map<String, String> allMapped = new LinkedHashMap<>();
        for (var entry : expectedByItem.entrySet()) {
            String rel = "assets/minecraft/items/" + entry.getKey() + ".json";
            Path file = ROOT.resolve(rel);
            assertTrue(Files.isRegularFile(file), "missing item definition: " + rel);

            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject model = root.getAsJsonObject("model");
            assertNotNull(model, rel + ": missing model object");
            assertTrue(isMinecraftId(model.get("type").getAsString(), "select"),
                    rel + ": model.type must be minecraft:select");
            assertTrue(isMinecraftId(model.get("property").getAsString(), "custom_model_data"),
                    rel + ": model.property must be minecraft:custom_model_data");
            if (model.has("index")) {
                assertEquals(0, model.get("index").getAsInt(), rel + ": custom_model_data index must be 0");
            }

            JsonElement fallbackEl = model.get("fallback");
            assertNotNull(fallbackEl, rel + ": select must define a fallback");
            assertTrue(fallbackEl.isJsonObject(), rel + ": fallback must be a JSON object");
            JsonObject fallback = fallbackEl.getAsJsonObject();
            assertTrue(fallback.has("type") && !fallback.get("type").getAsString().isBlank(),
                    rel + ": fallback must have a non-blank type");

            JsonArray cases = model.getAsJsonArray("cases");
            assertNotNull(cases, rel + ": missing cases array");
            Map<String, String> actualCases = new LinkedHashMap<>();
            for (JsonElement caseEl : cases) {
                JsonObject c = caseEl.getAsJsonObject();
                JsonObject target = c.getAsJsonObject("model");
                assertNotNull(target, rel + ": case missing model object");
                if (c.get("when").getAsString().equals("ironroost:projectile/mark_block")) {
                    assertTrue(isMinecraftId(target.get("type").getAsString(), "empty"), "the block of the vanilla style isn't seen");
                    continue;
                }
                assertTrue(isMinecraftId(target.get("type").getAsString(), "model"),
                        rel + ": case model.type must be minecraft:model");
                String targetModel = target.get("model").getAsString();

                JsonElement whenEl = c.get("when");
                assertNotNull(whenEl, rel + ": case missing when");
                if (whenEl.isJsonArray()) {
                    for (JsonElement keyEl : whenEl.getAsJsonArray()) {
                        String key = keyEl.getAsString();
                        assertNull(actualCases.put(key, targetModel), rel + ": duplicate case key " + key);
                    }
                } else {
                    String key = whenEl.getAsString();
                    assertNull(actualCases.put(key, targetModel), rel + ": duplicate case key " + key);
                }
            }
            assertEquals(entry.getValue(), actualCases, rel + ": custom_model_data cases mismatch");
            allMapped.putAll(actualCases);
        }

        assertEquals(82, allMapped.size(), "expected 7 turret, 7 turret base, 7 turret shell, 3 barrel, 6 other anti-air part, 8 projectile, 3 empty case, 6 flash, 3 barrier, 3 wave, 3 healing beam, 3 mark, 7 drone without power, 7 drone, 7 broken drone and 2 machine-gun drone part custom_model_data keys");
        for (String id : TURRET_IDS) {
            assertUnitModelAndTexture("turret", id);
        }
        for (String id : DRONE_IDS) {
            assertUnitModelAndTexture("drone", id);
            assertUnitModelAndTexture("drone", id + "_broken");
        }
    }

    @Test
    void theAssetGeneratorIsInTheRepository() {
        assertTrue(Files.isRegularFile(Path.of("build-support/gun-assets/editions.py")),
                "CREDITS.md says the models and textures come from this script");
    }

    private static void assertMonoOggVorbis(String file, byte[] b) {
        assertTrue(b.length >= 27, file + ": truncated Ogg page header");
        assertEquals("OggS", new String(b, 0, 4, StandardCharsets.US_ASCII), file + ": missing OggS capture pattern");
        assertEquals(0, b[4], file + ": unsupported Ogg stream version");
        assertTrue((b[5] & 0x02) != 0, file + ": first Ogg page must set BOS flag");
        int pageSegments = b[26] & 0xFF;
        assertTrue(pageSegments > 0, file + ": Ogg page has no segments");
        int vorbisOffset = 27 + pageSegments;
        assertTrue(b.length >= vorbisOffset + 30, file + ": truncated Vorbis identification header");
        assertEquals(1, b[vorbisOffset] & 0xFF, file + ": first packet must be Vorbis identification header");
        assertEquals("vorbis", new String(b, vorbisOffset + 1, 6, StandardCharsets.US_ASCII),
                file + ": missing Vorbis header signature");
        ByteBuffer vorbis = ByteBuffer.wrap(b, vorbisOffset + 7, 9).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(0, vorbis.getInt(), file + ": unsupported Vorbis version");
        int channels = vorbis.get() & 0xFF;
        assertEquals(1, channels, file + ": packaged sound must be mono (1 channel)");
        long sampleRate = Integer.toUnsignedLong(vorbis.getInt());
        assertTrue(sampleRate > 0, file + ": invalid Vorbis sample rate");
    }

    private static void assertUnitModelAndTexture(String kind, String id) throws Exception {
        String modelRel = "assets/ironroost/models/item/" + kind + "/" + id + ".json";
        Path modelFile = ROOT.resolve(modelRel);
        assertTrue(Files.isRegularFile(modelFile), "missing unit model: " + modelRel);
        assertTrue(JsonParser.parseString(Files.readString(modelFile, StandardCharsets.UTF_8)).isJsonObject(),
                modelRel + ": model must be a JSON object");

        String textureRel = "assets/ironroost/textures/item/" + kind + "/" + id + ".png";
        assertTrue(Files.isRegularFile(ROOT.resolve(textureRel)), "missing unit texture: " + textureRel);
    }

    private static boolean isMinecraftId(String value, String name) {
        return name.equals(value) || ("minecraft:" + name).equals(value);
    }
}
