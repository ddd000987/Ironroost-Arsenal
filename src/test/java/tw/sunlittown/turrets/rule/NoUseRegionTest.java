package tw.sunlittown.turrets.rule;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** {@code no-use-regions.turrets}: no turrets are placed in the listed WorldGuard regions. */
class NoUseRegionTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        t.platform.regions.installed = true;
        t.platform.regions.region(0, 0, "spawn");
    }

    private void close(String list) {
        t.edit("config.yml", "  turrets: []", "  turrets: " + list);
    }

    /** Why a turret can't go at x, or null where it can. */
    private String placeAt(int x) {
        var d = t.core.service().checkPlace(owner.player, t.burst(), TestCore.pos(x, 64, 0));
        return d == null ? null : d.langKey();
    }

    @Test
    void anEmptyListRefusesNothing() {
        t.core.reload();
        assertNull(placeAt(0));
    }

    @Test
    void aListedRegionIsClosedWhateverTheCapitals() {
        close("[Spawn]");
        assertEquals("place.blocked-region", placeAt(0));
        assertNull(placeAt(10), "outside the region");
        owner.with(RuleBook.PERM_BYPASS_REGION);
        assertNull(placeAt(0));
    }

    @Test
    void globalClosesEverywhere() {
        close("[__global__]");
        assertEquals("place.blocked-region", placeAt(10));
    }

    @Test
    void regionsThatCantBeReadRefuseNothing() {
        close("[spawn]");
        t.platform.regions.failing = true;
        assertNull(placeAt(0));
    }

    @Test
    void withoutWorldGuardItDoesNothingAndAReloadSaysSo() {
        t.platform.regions.installed = false;
        close("[spawn]");
        List<String> problems = t.core.reload();
        assertTrue(problems.stream().anyMatch(p -> p.contains("no-use-regions.turrets")), problems.toString());
        assertFalse(problems.stream().anyMatch(p -> p.contains("no-use-regions.drones")));
        assertNull(placeAt(0));
    }
}
