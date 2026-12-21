package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G03 review: a server updating from 1.0.0 (or from a dev build before G03) already has an ammo.yml without the gun
 * ammo kinds. It gets them on update (the "new list entries" step every ammo kind already used). A gun whose ammo kind
 * is missing anyway (the owner deleted it) is an error that names the gun and the kind, as for turrets and drones, and
 * never loads for free, also at start, when the files are used in spite of errors.
 */
class AmmoUpgradeTest {

    static final List<String> GUN_KINDS = List.of("pistol-round", "rifle-round", "shotgun-shell", "sniper-round", "rocket");

    @TempDir
    Path dir;

    /** The bundled ammo.yml without the given kinds (each entry with its indented lines). */
    static String ammoWithout(List<String> kinds) throws IOException {
        String text;
        try (InputStream in = AmmoUpgradeTest.class.getClassLoader().getResourceAsStream("ammo.yml")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        StringBuilder sb = new StringBuilder();
        boolean skipping = false;
        for (String line : text.split("\n", -1)) {
            if (line.startsWith("  ") && !line.startsWith("   ") && line.endsWith(":")
                    && kinds.contains(line.trim().replace(":", ""))) {
                skipping = true;
                continue;
            }
            if (skipping && line.startsWith("    ")) {
                continue;
            }
            skipping = false;
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /** data/bundled-list-entries.txt as 1.0.0 left it: every ammo kind it had, offered once. */
    private void markOffered(List<String> leftOut, boolean includeLeftOut) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = AmmoUpgradeTest.class.getClassLoader().getResourceAsStream("ammo.yml")) {
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        List<String> lines = new ArrayList<>();
        for (String kind : y.getConfigurationSection("items").getKeys(false)) {
            if (includeLeftOut || !leftOut.contains(kind)) {
                lines.add("ammo.yml:items." + kind);
            }
        }
        Files.createDirectories(dir.resolve("data"));
        Files.write(dir.resolve("data/bundled-list-entries.txt"), lines);
    }

    @Test
    void aServerUpdatingFromOneZeroGetsTheGunAmmoKindsAndCanReload() throws Exception {
        Files.writeString(dir.resolve("ammo.yml"), ammoWithout(GUN_KINDS));
        markOffered(GUN_KINDS, false);

        ReloadWorld r = new ReloadWorld(dir);
        assertEquals(List.of(), r.w.core.turrets().reloadErrors());
        YamlConfiguration onDisk = YamlConfiguration.loadConfiguration(dir.resolve("ammo.yml").toFile());
        for (String kind : GUN_KINDS) {
            assertTrue(onDisk.isConfigurationSection("items." + kind), kind + " is added to the owner's ammo.yml");
            assertNotNull(r.kind(kind), kind);
        }
        assertTrue(r.w.core.turrets().problems().stream().noneMatch(p -> p.contains("rifle-round")),
                r.w.core.turrets().problems().toString());

        r.hold("rifle");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        r.ticks(80);
        assertEquals(30, r.memory().magazine());
        assertEquals(10, r.carried("rifle-round"));
    }

    @Test
    void aGunWhoseAmmoTheOwnerDeletedIsReportedAndNeverLoadsForFree() throws Exception {
        Files.writeString(dir.resolve("ammo.yml"), ammoWithout(List.of("rifle-round")));
        markOffered(List.of("rifle-round"), true); // offered before, then deleted: it stays deleted

        ReloadWorld r = new ReloadWorld(dir);
        assertNull(r.kind("rifle-round"), "a kind the owner deleted is not put back");
        assertTrue(r.w.core.turrets().problems().stream()
                        .anyMatch(p -> p.contains("guns/rifle.yml") && p.contains("rifle-round") && p.contains("ammo.yml")),
                "the console says which gun lost which kind: " + r.w.core.turrets().problems());
        GunType rifle = r.w.type("rifle");
        assertNotNull(rifle, "the gun is still there");
        assertTrue(rifle.reload().needsAmmo(), "a missing kind never makes a gun free");
        assertFalse(rifle.reload().free());

        r.hold("rifle");
        r.setItemMagazine(0);
        r.reloadKey();
        r.ticks(80);
        assertEquals(0, r.memory().magazine(), "nothing to load it with");
        assertEquals(0, r.item().magazine());

        r.ammo("light", 5); // a kind it doesn't take: still nothing
        r.reloadKey();
        r.ticks(80);
        assertEquals(0, r.memory().magazine());

        r.w.core.turrets().reload();
        assertFalse(r.w.core.turrets().reloadErrors().isEmpty(),
                "/ir reload says to fix it, as for a turret or drone naming a missing kind");
        assertTrue(r.w.type("rifle").reload().needsAmmo(), "and the gun in use still isn't free");
    }

    @Test
    void aGunWithOneOfTwoKindsMissingLoadsTheOtherAndSwitchesOnlyToKnownKinds() throws Exception {
        Files.writeString(dir.resolve("ammo.yml"), ammoWithout(List.of("rifle-round")));
        markOffered(List.of("rifle-round"), true);

        ReloadWorld r = new ReloadWorld(dir); // duo.yml takes rifle-round and pistol-round
        r.hold("duo");
        r.setItemMagazine(0);
        r.ammo("pistol-round", 20);
        r.reloadKey();
        r.ticks(40);
        assertEquals(10, r.memory().magazine());
        assertEquals("pistol-round", r.memory().ammoId());
        r.switchKey();
        assertEquals("pistol-round", r.memory().ammoId(), "no switching to a kind ammo.yml doesn't have");
        assertEquals(10, r.memory().magazine(), "and the magazine stays");
    }
}
