package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Keeps {@code docs/gun-inventory.md} consistent with itself while later phases edit it: the file-by-file list of
 * WeaponMechanics 4.3.1 must still cover all 189 files and 25,301 lines, its totals line must add up, and every
 * decision must name a phase that fits it. (Checking it against the upstream sources needs those sources, so that
 * was done by hand in the G00 review.)
 */
class GunInventoryDocTest {

    private static final Pattern WM_ROW = Pattern.compile(
            "^\\| `([^`]+\\.(?:java|kt))` \\| (\\d+) \\| (Port|Rewrite|Defer|Skip) \\| ([^|]*) \\|");
    private static final Pattern MC_ROW = Pattern.compile(
            "^\\| ([^|]+) \\| (\\d+) \\| ([\\d,]+) \\| (Port(?: \\(a few\\))?|Rewrite|Defer|Skip) \\| ([^|]*) \\|");

    private static List<String> lines() throws Exception {
        return Files.readAllLines(Path.of("docs", "gun-inventory.md"));
    }

    @Test
    void everyWeaponMechanicsFileIsListedOnceWithAFittingPhase() throws Exception {
        Map<String, Integer> byDecision = new TreeMap<>();
        Set<String> paths = new HashSet<>();
        int files = 0;
        int total = 0;
        String totalsLine = null;
        for (String line : lines()) {
            if (line.startsWith("Totals:")) {
                totalsLine = line;
            }
            Matcher m = WM_ROW.matcher(line);
            if (!m.find()) {
                continue;
            }
            assertTrue(paths.add(m.group(1)), "listed twice: " + m.group(1));
            int n = Integer.parseInt(m.group(2));
            String decision = m.group(3);
            String phase = m.group(4).trim();
            files++;
            total += n;
            byDecision.merge(decision, n, Integer::sum);
            switch (decision) {
                case "Skip" -> assertEquals("—", phase, m.group(1));
                case "Defer" -> assertEquals("G07", phase, m.group(1));
                default -> assertTrue(phase.matches("G0[1-8]R?(, G0[1-8]R?)*"), m.group(1) + ": " + phase);
            }
        }
        assertEquals(189, files, "WeaponMechanics 4.3.1 weaponmechanics-core has 189 source files");
        assertEquals(25301, total, "and 25,301 lines");
        assertNotNull(totalsLine, "the totals line is there");
        for (Map.Entry<String, Integer> e : byDecision.entrySet()) {
            assertTrue(totalsLine.contains(e.getKey() + " " + e.getValue() + " lines"), totalsLine + " / " + e);
        }
    }

    @Test
    void theMechanicsCoreTableCoversTheWholeCore() throws Exception {
        Map<String, int[]> rows = new LinkedHashMap<>();
        for (String line : lines()) {
            Matcher m = MC_ROW.matcher(line);
            if (m.find()) {
                rows.put(m.group(1).trim(), new int[]{Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3).replace(",", ""))});
            }
        }
        assertEquals(189, rows.values().stream().mapToInt(r -> r[0]).sum(), "mechanicscore-core has 189 source files");
        assertEquals(23385, rows.values().stream().mapToInt(r -> r[1]).sum(), "and 23,385 lines");
        assertTrue(rows.keySet().stream().anyMatch(k -> k.contains("HitBox")), "hit boxes are needed for body parts");
    }

    @Test
    void theOneNonMitFileInMechanicsCoreIsFlagged() throws Exception {
        String text = String.join("\n", lines());
        assertTrue(text.contains("StringPersistentType.java") && text.contains("Apache-2.0"),
                "MechanicsCore has one Apache-2.0 file; the inventory must say not to copy it");
    }
}
