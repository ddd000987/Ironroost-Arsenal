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
}
