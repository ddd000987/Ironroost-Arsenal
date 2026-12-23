package tw.sunlittown.turrets.ammo;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The M05 review's open point (decided in M09): ammo.yml's rounds per item changed while the server was off. The
 * rounds already loaded are worth the same number of items afterwards (rounded down), so no change of the file
 * hands out more items than were put in.
 */
class AmmoRateChangeTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }
    final BlockPos at = TestCore.pos(0, 64, 0);

    private static void setShellRounds(Path dir, long rounds) throws Exception {
        Path f = dir.resolve("ammo.yml");
        String text = Files.readString(f);
        String now = text.replaceFirst("(  shell:\\n    material: IRON_NUGGET\\n    rounds: )\\d+", "$1" + rounds);
        assertNotEquals(text, now);
        Files.writeString(f, now);
    }

    @Test
    void fewerRoundsPerItemShrinksWhatIsLoadedSoNoMoreItemsComeOut() throws Exception {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        Turret turret = t.placeNew(bob, at);
        AmmoItem shell = t.core.ammo().catalog().get("shell");
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 2);
        assertEquals(2, t.core.ammo().deposit(bob.player, turret, shell, 2, -1));
        assertEquals(64, turret.ammoAccount().get("shell"));
        t.core.stop();

        setShellRounds(dir, 1);
        TestCore again = new TestCore(dir);
        Mocks.TestPlayer bob2 = new Mocks.TestPlayer("Bob", bob.id).with(Mocks.DEFAULT_PERMS);
        again.platform.players.put(bob2.id, bob2.player);
        Turret loaded = again.core.turrets().byId(turret.id());
        assertEquals(2, loaded.ammoAccount().get("shell"), "2 items in, worth 2 items now");
        assertEquals(2, again.core.ammo().withdraw(bob2.player, loaded, again.core.ammo().catalog().get("shell"), 64));
        assertEquals(Map.of("ammo:shell", 2), again.platform.receivedTotals(bob2));
        assertTrue(again.platform.warnings.stream().anyMatch(m -> m.contains("shell") && m.contains("32") && m.contains("1")),
                again.platform.warnings.toString());
        again.core.stop();

        TestCore third = new TestCore(dir);
        assertTrue(third.platform.warnings.stream().noneMatch(m -> m.contains("rounds per item")), "told once");
        third.core.stop();
    }

    @Test
    void moreRoundsPerItemGrowsWhatIsLoadedAndAPartItemRoundsDown() throws Exception {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        Turret turret = t.placeNew(bob, at);
        AmmoItem shell = t.core.ammo().catalog().get("shell");
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 2);
        t.core.ammo().deposit(bob.player, turret, shell, 2, -1);
        turret.ammoAccount(); // 64 rounds
        t.core.ammo().setByCommand(turret, 0);
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 2);
        t.core.ammo().deposit(bob.player, turret, shell, 2, -1);
        t.core.stop();

        setShellRounds(dir, 48);
        TestCore again = new TestCore(dir);
        assertEquals(96, again.core.turrets().byId(turret.id()).ammoAccount().get("shell"));
        again.core.stop();

        setShellRounds(dir, 10);
        TestCore third = new TestCore(dir);
        assertEquals(20, third.core.turrets().byId(turret.id()).ammoAccount().get("shell"));
        third.core.stop();
    }
}
