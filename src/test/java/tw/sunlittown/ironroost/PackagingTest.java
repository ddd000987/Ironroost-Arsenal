package tw.sunlittown.ironroost;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The jar is one plugin with one entry point, under Ironroost-Arsenal's own name, and it never phones home. */
class PackagingTest {

    static YamlConfiguration pluginYml() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('/');
        y.loadFromString(new String(PackagingTest.class.getClassLoader().getResourceAsStream("plugin.yml").readAllBytes(),
                StandardCharsets.UTF_8));
        return y;
    }

    static List<Path> sources(String root) throws Exception {
        try (Stream<Path> files = Files.walk(Path.of(root))) {
            return files.filter(Files::isRegularFile).toList();
        }
    }

    /** The text files under {@code root}: the resource pack's textures (PNG) and sounds (Ogg) are binary and have no names to look for. */
    static List<Path> textSources(String root) throws Exception {
        return sources(root).stream().filter(f -> !f.getFileName().toString().endsWith(".png")
                && !f.getFileName().toString().endsWith(".ogg")).toList();
    }

    @Test
    void thereIsOnePluginAndOneEntryPoint() throws Exception {
        YamlConfiguration y = pluginYml();
        assertEquals("Ironroost-Arsenal", y.getString("name"));
        assertEquals(IronroostPlugin.class.getName(), y.getString("main"));
        assertEquals(List.of("arsenal", "drone"), new ArrayList<>(y.getConfigurationSection("commands").getKeys(false)));
        List<String> entryPoints = new ArrayList<>();
        for (Path f : sources("src/main/java")) {
            if (Files.readString(f).contains("extends JavaPlugin")) {
                entryPoints.add(f.getFileName().toString());
            }
        }
        assertEquals(List.of("IronroostPlugin.java"), entryPoints);
    }

    @Test
    void everyPermissionIsUnderIronroost() throws Exception {
        for (String perm : pluginYml().getConfigurationSection("permissions").getKeys(false)) {
            assertTrue(perm.startsWith("ironroost."), perm);
        }
    }

    @Test
    void noOldNamesAreLeftInTheResources() throws Exception {
        List<String> found = new ArrayList<>();
        for (Path f : textSources("src/main/resources")) {
            String text = Files.readString(f);
            for (String old : List.of("sunlitturrets", "SunlitTurrets", "battledrones", "BattleDrones", "/st ")) {
                if (text.contains(old)) {
                    found.add(f.getFileName() + ": " + old);
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void noParticularServersPluginIsNamed() throws Exception {
        // a general plugin: money goes through any Vault economy, so no one server's own plugin is named
        List<String> found = new ArrayList<>();
        for (String root : List.of("src/main/resources", "src/main/java")) {
            for (Path f : textSources(root)) {
                if (Files.readString(f).contains("SunlitEconomy")) {
                    found.add(f.getFileName().toString());
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void onlyTheExpansionTouchesPlaceholderApi() throws Exception {
        // PlaceholderAPI is optional: its classes may only be named where they are loaded after checking it's there
        List<String> found = new ArrayList<>();
        for (Path f : sources("src/main/java")) {
            if (Files.readString(f).contains("me.clip") && !f.getFileName().toString().equals("IronroostExpansion.java")) {
                found.add(f.getFileName().toString());
            }
        }
        assertEquals(List.of(), found);
    }

    /**
     * PacketEvents is optional (gun plan decision D3): only the hook that is loaded after checking it's there may name
     * its classes, and plugin.yml may never make it a hard dependency or a library to download.
     */
    @Test
    void packetEventsStaysOptional() throws Exception {
        List<String> found = new ArrayList<>();
        for (Path f : sources("src/main/java")) {
            String text = Files.readString(f);
            if ((text.contains("com.github.retrooper") || text.contains("io.github.retrooper"))
                    && !f.getFileName().toString().equals("PacketEventsZoom.java")) {
                found.add(f.getFileName().toString());
            }
        }
        assertEquals(List.of(), found);
        YamlConfiguration y = pluginYml();
        for (String key : List.of("depend", "libraries")) {
            for (String entry : y.getStringList(key)) {
                assertFalse(entry.toLowerCase(java.util.Locale.ROOT).contains("packetevents"), key + ": " + entry);
            }
        }
    }

    @Test
    void nothingSendsDataOutOrChecksForUpdates() throws Exception {
        List<String> found = new ArrayList<>();
        for (Path f : sources("src/main/java")) {
            String text = Files.readString(f);
            for (String bad : List.of("org.bstats", "Metrics(", "spigotmc.org", "api.spiget.org", "HttpURLConnection", "HttpClient")) {
                if (text.contains(bad)) {
                    found.add(f.getFileName() + ": " + bad);
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void theLicenseAndNoticeAreThere() throws Exception {
        assertTrue(Files.readString(Path.of("LICENSE")).contains("GNU GENERAL PUBLIC LICENSE"));
        String notice = Files.readString(Path.of("NOTICE"));
        assertTrue(notice.contains("MathiasMC"), "the author of BattleDrones, which inspired the drones, is credited");
        assertNotNull(PackagingTest.class.getClassLoader().getResource("LICENSE"), "LICENSE is packed in the jar");
        assertNotNull(PackagingTest.class.getClassLoader().getResource("NOTICE"), "NOTICE is packed in the jar");
    }

    /** The code, the packs and the companion mod are under one license, with the same additional terms. */
    @Test
    void everyPartNamesTheSameLicense() throws Exception {
        String notice = Files.readString(Path.of("NOTICE"));
        assertTrue(notice.contains("SPDX: GPL-3.0-or-later"));
        for (String term : List.of("1. Attribution", "2. Names", "3. Addons")) {
            assertTrue(notice.contains(term), term);
        }
        assertTrue(Files.readString(Path.of("companion-fabric/build.gradle"))
                .contains("\"license\": supporter ? \"LicenseRef-Ironroost-Arsenal-Supporter\" : \"GPL-3.0-or-later\""));
        for (String pack : List.of("resourcepack", "resourcepack-vanilla")) {
            String credits = Files.readString(Path.of("src/main/resources", pack, "CREDITS.md"));
            assertTrue(credits.contains("GPL-3.0-or-later"), pack);
            assertFalse(credits.contains("All rights reserved"), pack);
        }
    }

    /** WeaponMechanics and MechanicsCore are MIT: their copyright and license text must travel with the code. */
    @Test
    void theMitLicensesOfTheGunSourcesAreThere() throws Exception {
        String notice = Files.readString(Path.of("NOTICE"));
        assertTrue(notice.contains("WeaponMechanics") && notice.contains("MechanicsCore"), "the gun sources are credited");
        assertTrue(notice.contains("DeeCaaD") && notice.contains("CJCrafter"), "their authors are named");
        for (String name : List.of("WeaponMechanics-MIT.txt", "MechanicsCore-MIT.txt")) {
            String text = Files.readString(Path.of("licenses", name));
            assertTrue(text.startsWith("MIT License"), name);
            assertTrue(text.contains("Copyright (c) 2021 DeeCaaD") && text.contains("Copyright (c) 2025 CJCrafter"), name);
            assertTrue(text.contains("The above copyright notice and this permission notice shall be included"), name);
            assertNotNull(PackagingTest.class.getClassLoader().getResource("licenses/" + name), name + " is packed in the jar");
        }
    }

    /** Drone items must never read as turret items, even with the same type id: turret keys name the kind. */
    @Test
    void turretItemKeysNameTheirKindAndAmmoIsShared() {
        java.util.List<String> turretKeys = java.util.List.of(tw.sunlittown.turrets.platform.BukkitPlatform.TURRET_TYPE_KEY,
                tw.sunlittown.turrets.platform.BukkitPlatform.TURRET_LEVEL_KEY,
                tw.sunlittown.turrets.platform.BukkitPlatform.TURRET_USED_KEY,
                tw.sunlittown.turrets.platform.BukkitPlatform.HOLOGRAM_KEY);
        for (String k : turretKeys) {
            assertTrue(k.startsWith("turret_"), k);
            assertTrue(k.matches("[a-z0-9_]+"), k + " is a valid key");
        }
        assertEquals(turretKeys.size(), new java.util.HashSet<>(turretKeys).size());
        assertEquals("ammo", tw.sunlittown.turrets.platform.BukkitPlatform.AMMO_KEY, "one ammo item for turrets and drones");
    }
}
