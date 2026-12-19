package tw.sunlittown.ironroost.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shared unit classes must not know about turrets, blocks or the server, so drones can use them as they are
 * (plan section 3.1: the core never imports the old turret model or server objects).
 */
class CoreIndependenceTest {

    static final Path CORE = Path.of("src/main/java/tw/sunlittown/ironroost/core");

    @Test
    void sharedUnitClassesUseNoTurretOrServerClasses() throws IOException {
        List<String> found = new ArrayList<>();
        // every file under core/, sub-packages included, and server classes written out in full as well as imported
        try (Stream<Path> files = Files.walk(CORE)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String line : Files.readAllLines(f)) {
                    String l = line.trim();
                    if (l.startsWith("import ") && (l.contains("tw.sunlittown.turrets") || l.contains("org.bukkit")
                            || l.contains("net.kyori") || l.contains("io.papermc"))) {
                        found.add(f.getFileName() + ": " + l);
                    }
                    if (l.startsWith("import ") && l.contains("me.MathiasMC")) {
                        found.add(f.getFileName() + ": " + l);
                    }
                    if (!l.startsWith("*") && !l.startsWith("//") && !l.startsWith("/*") && (l.contains("BlockPos")
                            || l.contains("tw.sunlittown.turrets.") || l.contains("org.bukkit.")
                            || l.contains("me.MathiasMC.") || l.contains("JavaPlugin"))) {
                        found.add(f.getFileName() + ": " + l);
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void theUnitClassesAreThere() {
        for (String name : new String[] {"UnitKind", "UnitRef", "UnitSnapshot", "UnitPort", "UnitChange", "ChangeResult",
                "UnitPosition", "TargetPrefs", "AmmoView", "UnitPorts"}) {
            assertTrue(Files.exists(CORE.resolve(name + ".java")), name);
        }
    }

    /**
     * Weapons and the files they come from are shared by turrets and drones too: weapon/ and config/ may read
     * configuration sections (org.bukkit.configuration) but know nothing of turrets, blocks or the running server.
     * The storage (store/, M04) holds both kinds of unit, so the same goes for it.
     */
    @Test
    void weaponConfigAndStorageClassesUseNoTurretOrServerClasses() throws IOException {
        List<String> found = new ArrayList<>();
        for (String dir : new String[] {"weapon", "config", "store", "ammo"}) {
            try (Stream<Path> files = Files.walk(Path.of("src/main/java/tw/sunlittown/ironroost", dir))) {
                for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    for (String line : Files.readAllLines(f)) {
                        String l = line.trim();
                        if (l.startsWith("*") || l.startsWith("//") || l.startsWith("/*")) {
                            continue;
                        }
                        boolean server = l.contains("org.bukkit.") && !l.contains("org.bukkit.configuration.");
                        if (server || l.contains("tw.sunlittown.turrets.") || l.contains("JavaPlugin") || l.contains("BlockPos")
                                || l.contains("me.MathiasMC.")) {
                            found.add(dir + "/" + f.getFileName() + ": " + l);
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }
}
