package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.pack.Delivery;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.ironroost.gun.pack.PackBuilder;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Every pack style gets its own zip; config.yml's theme picks the one sent; owners add styles as folders. */
class PackStylesTest {

    private static final String URL = "https://files.example.com/pack.zip";

    @TempDir
    Path dir;
    private GunWorld w;

    @AfterEach
    void stop() {
        if (w != null) {
            w.core.stop();
        }
    }

    private GunPackService start(String... resourcePack) {
        w = PackWorld.start(dir, resourcePack);
        return w.guns().pack();
    }

    private void put(String file, String text) throws IOException {
        Path p = dir.resolve("resourcepack").resolve(file);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private Map<String, String> zip(String style) throws IOException {
        Path file = dir.resolve("resourcepack").resolve(PackBuilder.zipName(style));
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(Files.readAllBytes(file)))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                out.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private List<String> problems() {
        return w.core.turrets().problems();
    }

    @Test
    void eachStyleHasItsOwnZipAndTheSingleOldOneGoes() throws IOException {
        put("Ironroost-Arsenal-pack.zip", "from an older version");
        GunPackService pack = start("delivery: none");
        Map<String, String> modern = zip("modern");
        Map<String, String> laser = zip("laser");
        assertFalse(Files.exists(dir.resolve("resourcepack/Ironroost-Arsenal-pack.zip")));
        assertTrue(modern.get("pack.mcmeta").contains("Ironroost-Arsenal | Field Operations"), modern.get("pack.mcmeta"));
        assertTrue(laser.get("pack.mcmeta").contains("Ironroost-Arsenal | Prism Array"), laser.get("pack.mcmeta"));
        for (Map<String, String> files : List.of(modern, laser)) {
            assertTrue(files.containsKey("assets/ironroost/lang/en_us.json"));
            assertTrue(files.containsKey("assets/ironroost/lang/zh_tw.json"));
        }
        assertNotEquals(modern.get("assets/ironroost/lang/en_us.json"), laser.get("assets/ironroost/lang/en_us.json"));
        assertEquals("Ironroost-Arsenal-pack-modern.zip", pack.zipFile().getFileName().toString());
        assertEquals(List.of(), problems());
    }

    @Test
    void theThemeIsTheStyleSent() throws IOException {
        GunPackService pack = start("delivery: url", "url: " + URL, "theme: Laser");
        assertEquals("Ironroost-Arsenal-pack-laser.zip", pack.zipFile().getFileName().toString());
        assertArrayEquals(Files.readAllBytes(pack.zipFile()), pack.built().bytes());
        assertTrue(pack.sending());
        assertTrue(Files.exists(dir.resolve("resourcepack/Ironroost-Arsenal-pack-modern.zip")));
    }

    @Test
    void anUnknownThemeIsReportedAndNothingIsSent() throws IOException {
        GunPackService pack = start("delivery: url", "url: " + URL, "theme: nope", "send-delay-ticks: 0");
        assertTrue(problems().stream().anyMatch(p -> p.contains("resource-pack.theme") && p.contains("nope")
                && p.contains("modern, laser")), problems().toString());
        assertFalse(pack.sending());
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com");
        w.ticks(5);
        assertEquals(List.of(), PackWorld.sent(ann));
        assertTrue(Files.exists(dir.resolve("resourcepack/Ironroost-Arsenal-pack-modern.zip")));
        assertTrue(Files.exists(dir.resolve("resourcepack/Ironroost-Arsenal-pack-laser.zip")));
    }

    @Test
    void anUnknownThemeOpensNoPort() {
        w = PackWorld.start(dir, true, "delivery: self-host", "theme: nope", "self-host:", "  bind: 127.0.0.1", "  port: 8163");
        assertEquals(Delivery.SELF_HOST, w.guns().pack().settings().delivery());
        assertEquals(-1, w.guns().pack().servingPort());
    }

    @Test
    void aStyleFromTheServersFolderIsFilledInFromTheOneItIsBasedOn() throws IOException {
        put("styles/retro/style.yml", "title: 'Retro \"Pack\"'\nbased-on: modern\n");
        put("styles/retro/assets/ironroost/lang/en_us.json", "{\"ironroost.gun-types.rifle.name\": \"Old\"}");
        put("overrides/assets/ironroost/from-modern.txt", "modern's override");
        put("overrides-retro/assets/ironroost/from-retro.txt", "retro's override");
        put("overrides-laser/assets/ironroost/from-laser.txt", "laser's override");
        GunPackService pack = start("delivery: none", "theme: retro");
        Map<String, String> retro = zip("retro");
        Map<String, String> modern = zip("modern");
        assertEquals("{\"ironroost.gun-types.rifle.name\": \"Old\"}", retro.get("assets/ironroost/lang/en_us.json"));
        assertEquals(modern.get("assets/ironroost/lang/zh_tw.json"), retro.get("assets/ironroost/lang/zh_tw.json"));
        assertEquals("modern's override", retro.get("assets/ironroost/from-modern.txt"));
        assertEquals("retro's override", retro.get("assets/ironroost/from-retro.txt"));
        assertFalse(retro.containsKey("assets/ironroost/from-laser.txt"));
        assertFalse(modern.containsKey("assets/ironroost/from-retro.txt"));
        assertFalse(retro.containsKey("style.yml"));
        assertTrue(retro.get("pack.mcmeta").contains("\"Retro \\\"Pack\\\"\""), retro.get("pack.mcmeta"));
        assertEquals("Ironroost-Arsenal-pack-retro.zip", pack.zipFile().getFileName().toString());
        assertEquals(List.of(), problems());
    }

    @Test
    void aStyleBasedOnNothingGetsOneWarningForWhatItLacks() throws IOException {
        put("styles/bare/style.yml", "title: Bare\nbased-on: none\n");
        put("styles/bare/assets/ironroost/lang/en_us.json", "{}");
        start("delivery: none", "theme: bare");
        List<String> about = problems().stream().filter(p -> p.startsWith("Resource pack")).toList();
        assertEquals(1, about.size(), about.toString());
        assertTrue(about.get(0).contains("resourcepack/styles/bare") && about.get(0).matches("(?s).*lacks \\d{2,} file.*")
                && about.get(0).contains("assets/"), about.get(0));
        assertEquals("{}", zip("bare").get("assets/ironroost/lang/en_us.json"));
    }

    @Test
    void badNamesBundledNamesAndCirclesAreWarnedAbout() throws IOException {
        put("styles/My Style/style.yml", "title: x\n");
        put("styles/laser/style.yml", "title: x\n");
        put("styles/one/style.yml", "based-on: two\n");
        put("styles/two/style.yml", "based-on: one\n");
        put("styles/lost/style.yml", "based-on: nowhere\n");
        start("delivery: none");
        List<String> about = problems();
        assertTrue(about.stream().anyMatch(p -> p.contains("My Style") && p.contains("lower case")), about.toString());
        assertTrue(about.stream().anyMatch(p -> p.contains("styles/laser") && p.contains("bundled")), about.toString());
        assertTrue(about.stream().anyMatch(p -> p.contains("leads back")), about.toString());
        assertTrue(about.stream().anyMatch(p -> p.contains("'nowhere' is not a style")), about.toString());
        assertTrue(Files.exists(dir.resolve("resourcepack/Ironroost-Arsenal-pack-one.zip")));
        assertFalse(Files.exists(dir.resolve("resourcepack/Ironroost-Arsenal-pack-My Style.zip")));
    }

    @Test
    void rebuildWritesEveryStyle() throws IOException {
        GunPackService pack = start("delivery: none");
        assertFalse(pack.rebuild().changed());
        String sent = pack.built().sha1Hex();
        put("overrides-laser/assets/ironroost/added.txt", "new");
        Files.delete(dir.resolve("resourcepack/Ironroost-Arsenal-pack-modern.zip"));
        assertTrue(pack.rebuild().changed());
        assertEquals("new", zip("laser").get("assets/ironroost/added.txt"));
        assertTrue(Files.exists(dir.resolve("resourcepack/Ironroost-Arsenal-pack-modern.zip")));
        assertEquals(sent, pack.built().sha1Hex(), "the style in use did not change");
    }
}
