package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * G04 (plan 6.4, 9.2): PacketEvents stays optional. Its classes are named only by {@code hooks/PacketEventsZoom}, which
 * the gun port reaches through a nested holder class only after finding the plugin; the plugin and its zoom code load and
 * run without PacketEvents on the class path; plugin.yml makes it a soft dependency only, and it is never packed.
 */
class PacketEventsIsolationTest {

    static final Path CLASSES = Path.of("target", "classes");
    static final byte[] PACKETEVENTS = "com/github/retrooper".getBytes(StandardCharsets.UTF_8);

    @Test
    void onlyTheHookClassesNamePacketEvents() throws IOException {
        List<String> naming = new ArrayList<>();
        try (Stream<Path> all = Files.walk(CLASSES)) {
            for (Path f : all.filter(p -> p.toString().endsWith(".class")).toList()) {
                if (contains(Files.readAllBytes(f), PACKETEVENTS)) {
                    naming.add(CLASSES.relativize(f).toString().replace('\\', '/'));
                }
            }
        }
        assertFalse(naming.isEmpty(), "the hook is compiled");
        for (String c : naming) {
            assertTrue(c.startsWith("tw/sunlittown/ironroost/hooks/PacketEventsZoom"), c);
        }
        byte[] hook = "tw/sunlittown/ironroost/hooks/PacketEventsZoom".getBytes(StandardCharsets.UTF_8);
        List<String> reaching = new ArrayList<>();
        try (Stream<Path> all = Files.walk(CLASSES)) {
            for (Path f : all.filter(p -> p.toString().endsWith(".class")).toList()) {
                String c = CLASSES.relativize(f).toString().replace('\\', '/');
                if (!c.startsWith("tw/sunlittown/ironroost/hooks/PacketEventsZoom") && contains(Files.readAllBytes(f), hook)) {
                    reaching.add(c);
                }
            }
        }
        assertEquals(List.of("tw/sunlittown/ironroost/gun/BukkitGunPort$PacketHook.class"), reaching,
                "only the holder class the port calls after finding the plugin");
    }

    @Test
    void theGunPortLoadsAndRunsWithoutPacketEvents() throws Exception {
        try (URLClassLoader loader = withoutPacketEvents()) {
            Class<?> port = Class.forName("tw.sunlittown.ironroost.gun.BukkitGunPort", true, loader);
            Object p = port.getConstructor().newInstance();
            assertNotNull(p, "made with its three zoom ways, none of them PacketEvents");
            Class.forName("tw.sunlittown.ironroost.gun.GunsCore", true, loader);
            Class.forName("tw.sunlittown.ironroost.gun.GunScoping", true, loader);
            Class.forName("tw.sunlittown.ironroost.gun.GunListener", true, loader);
            // the guard is real: the hook itself can't be used without PacketEvents
            Class<?> hook = Class.forName("tw.sunlittown.ironroost.hooks.PacketEventsZoom", false, loader);
            assertThrows(NoClassDefFoundError.class, () -> hook.getMethod("create", String[].class)
                    .invoke(null, (Object) new String[1]));
        }
    }

    @Test
    void pluginYmlMakesItASoftDependencyOnly() throws IOException {
        YamlConfiguration y;
        try (var in = getClass().getResourceAsStream("/plugin.yml")) {
            y = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        assertTrue(y.getStringList("softdepend").contains("packetevents"), "loaded first when it is there (its name is lower case)");
        for (String key : List.of("depend", "loadbefore", "libraries")) {
            for (String entry : y.getStringList(key)) {
                assertFalse(entry.toLowerCase(java.util.Locale.ROOT).contains("packetevents"), key + ": " + entry);
            }
        }
        String pom = Files.readString(Path.of("pom.xml"));
        int at = pom.indexOf("<artifactId>packetevents-api</artifactId>");
        assertTrue(at > 0);
        String dependency = pom.substring(pom.lastIndexOf("<dependency>", at), pom.indexOf("</dependency>", at));
        assertTrue(dependency.contains("<scope>provided</scope>"), "compiled against, never packed: " + dependency);
    }

    /** The main classes and the server API, without PacketEvents (as on a server that doesn't have it). */
    static URLClassLoader withoutPacketEvents() throws IOException {
        ClassLoader app = PacketEventsIsolationTest.class.getClassLoader();
        ClassLoader hiding = new ClassLoader(app.getParent()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("com.github.retrooper.") || name.startsWith("io.github.retrooper.")
                        || name.startsWith("tw.sunlittown.")) {
                    throw new ClassNotFoundException(name);
                }
                try {
                    return super.loadClass(name, resolve);
                } catch (ClassNotFoundException e) {
                    return app.loadClass(name); // the server API and libraries from the test class path
                }
            }
        };
        return new URLClassLoader(new URL[] {CLASSES.toUri().toURL()}, hiding);
    }

    static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
