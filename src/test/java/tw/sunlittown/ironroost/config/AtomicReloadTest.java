package tw.sunlittown.ironroost.config;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.turrets.combat.TurretTicker;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.type.TurretType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A reload is read and checked in full before anything changes. With an error in any file nothing changes:
 * turrets keep the settings they had and keep firing (plan M03: "a broken file on reload, old units still fire").
 */
class AtomicReloadTest {

    @TempDir
    Path dir;
    TestCore t;
    Turret turret;
    TurretType burstBefore;
    TurretTicker tickerBefore;
    long versionBefore;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        turret = t.place(Mocks.player(t.platform, "Owner"), TestCore.pos(0, 64, 0));
        burstBefore = t.burst();
        tickerBefore = t.core.ticker();
        versionBefore = t.core.catalog().version();
    }

    void write(String file, String from, String to) throws Exception {
        Path f = dir.resolve(file);
        String text = Files.readString(f);
        assertTrue(text.contains(from), file + " has " + from);
        Files.writeString(f, text.replace(from, to));
    }

    /** Puts a zombie in range, fires once and returns how much damage it took. */
    double fireAtAZombie() {
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20);
        t.platform.entities.add(z);
        t.platform.hits.clear();
        t.fire();
        t.platform.entities.remove(z);
        return t.platform.hits.stream().filter(h -> h.target() == z).mapToDouble(h -> h.amount()).sum();
    }

    void assertNothingChanged(List<String> problems) {
        assertTrue(problems.getLast().startsWith("Reload refused"), problems.toString());
        assertSame(burstBefore, t.burst(), "the type in use is the one from before");
        assertEquals(versionBefore, t.core.catalog().version(), "the catalog in use is the one from before");
        assertSame(tickerBefore, t.core.ticker(), "the turret loop wasn't restarted");
        assertTrue(t.platform.repeating.contains(tickerBefore), "and is still scheduled");
        assertEquals(8, t.platform.repeating.size(), "the seven turret loops and the storage tick");
        assertEquals(4.0, fireAtAZombie(), "the turret still fires with its old numbers");
    }

    @Test
    void aWeaponFileThatCantBeReadChangesNothing() throws Exception {
        write("turrets/burst.yml", "    range: 12\n", "    range: 15\n");
        Files.writeString(dir.resolve("weapons/burst.yml"), "id: burst\nbehavior: [hitscan\n");
        List<String> problems = t.core.reload();
        assertTrue(problems.stream().anyMatch(p -> p.contains("weapons/burst.yml has a format error")), problems.toString());
        assertNothingChanged(problems);
        assertEquals(12, t.burst().stats(1).range(), "not even the good change in the other file is used");
        assertSame(problems, t.core.problems());
    }

    @Test
    void aTurretFileNamingAMissingWeaponChangesNothing() throws Exception {
        write("turrets/burst.yml", "weapon: burst", "weapon: lazer");
        assertNothingChanged(t.core.reload());
    }

    @Test
    void aWeaponWithAnUnknownBehaviorChangesNothing() throws Exception {
        write("weapons/burst.yml", "behavior: hitscan", "behavior: lazer"); // laser is a drone behavior since M08
        List<String> problems = t.core.reload();
        assertTrue(problems.stream().anyMatch(p -> p.contains("weapons/burst.yml behavior: 'lazer'")), problems.toString());
        assertNothingChanged(problems);
    }

    @Test
    void twoTurretTypesWithOneIdChangeNothing() throws Exception {
        Files.writeString(dir.resolve("turrets/copy.yml"), Files.readString(dir.resolve("turrets/burst.yml"))
                .replace("block: LODESTONE", "block: OBSIDIAN"));
        assertNothingChanged(t.core.reload());
    }

    @Test
    void aBrokenMenuOrConfigFileChangesNothing() throws Exception {
        String menus = Files.readString(dir.resolve("menus.yml"));
        Files.writeString(dir.resolve("menus.yml"), "main: [this is: not: valid\n");
        assertNothingChanged(t.core.reload());
        Files.writeString(dir.resolve("menus.yml"), menus);
        write("config.yml", "scan-interval-ticks: 5", "scan-interval-ticks: [5");
        assertNothingChanged(t.core.reload());
        assertEquals(5, t.core.settings().scanIntervalTicks());
    }

    @Test
    void afterTheFixTheNextReloadPutsEverythingInUse() throws Exception {
        write("turrets/burst.yml", "    range: 12\n", "    range: 15\n");
        write("weapons/burst.yml", "damage: 4.0", "damage: [4");
        assertNothingChanged(t.core.reload());
        write("weapons/burst.yml", "damage: [4", "damage: 6.0");
        List<String> problems = t.core.reload();
        assertEquals(List.of(), problems);
        assertNotSame(burstBefore, t.burst());
        assertEquals(15, t.burst().stats(1).range());
        assertEquals(versionBefore + 1, t.core.catalog().version());
        assertEquals(15, t.core.catalog().stats(UnitKind.TURRET, "burst", null, 1).range());
        assertEquals(versionBefore + 1, t.core.catalog().stats(UnitKind.TURRET, "burst", null, 1).configVersion());
        assertEquals(6.0, fireAtAZombie());
    }

    @Test
    void anUnexpectedFailureWhilePuttingFilesInUseStillLeavesTheTurretLoopRunning() throws Exception {
        // a money cost makes the reload ask the economy plugin, which here throws
        write("turrets/burst.yml", "    crit-chance: 0.05\n    cost:\n", "    crit-chance: 0.05\n    cost:\n      money: 10\n");
        t.platform.wallet.failActive = new IllegalStateException("economy plugin broke");
        assertThrows(IllegalStateException.class, () -> t.core.reload());
        assertEquals(8, t.platform.repeating.size(), "every loop was started again (seven turret loops and the storage tick)");
        assertTrue(t.platform.repeating.contains(t.core.ticker()));
        t.platform.wallet.failActive = null;
        assertEquals(4.0, fireAtAZombie(), "turrets still fire");
    }

    @Test
    void warningsAloneDontStopAReload() throws Exception {
        write("turrets/burst.yml", "    range: 12\n", "    range: 500\n");
        List<String> problems = t.core.reload();
        assertFalse(problems.isEmpty());
        assertTrue(problems.stream().noneMatch(p -> p.startsWith("Reload refused")), problems.toString());
        assertEquals(64, t.burst().stats(1).range(), "used, with the server-wide limit");
    }
}
