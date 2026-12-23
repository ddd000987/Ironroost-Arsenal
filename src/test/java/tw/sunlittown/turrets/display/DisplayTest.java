package tw.sunlittown.turrets.display;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.TrustedList;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DisplayTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    Turret turret;
    final BlockPos at = TestCore.pos(0, 64, 0);

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
        turret = t.placeNew(bob, at);
    }

    void tick() {
        t.core.displays().run();
    }

    FakePlatform.FakeHologram text() {
        return t.platform.holograms.get(turret.id());
    }

    @Test
    void showsOwnerTypeLevelAndAmmo() {
        tick();
        FakePlatform.FakeHologram h = text();
        assertNotNull(h);
        assertTrue(h.visibleToAll);
        String s = h.plain();
        assertTrue(s.contains("Bob"), s);
        assertTrue(s.contains("Burst Turret"), s);
        assertTrue(s.contains("Lv.1"), s);
        assertTrue(s.contains("32/256"), s);
        assertEquals(1.6, h.style.height(), 1e-9);
        Turret large = t.placeType(bob, "rapid", TestCore.pos(20, 64, 0));
        tick();
        assertEquals(1.6 + TurretDisplays.LARGE_RAISE, t.platform.holograms.get(large.id()).style.height(), 1e-9,
                "above the gun of a large turret");
    }

    @Test
    void theTextFollowsChangesWithoutMakingANewOne() {
        tick();
        t.core.ammo().setByCommand(turret, 0);
        t.core.upgrades().setLevel(turret, 2);
        tick();
        String s = text().plain();
        assertTrue(s.contains("Out of ammo"), s);
        assertTrue(s.contains("Lv.2"), s);
        assertEquals(1, t.platform.hologramsMade);
    }

    @Test
    void infiniteAndNoAmmoTypesSayso() {
        t.core.ammo().setInfinite(turret, true);
        tick();
        assertTrue(text().plain().contains("infinite"), text().plain());
        t.edit("weapons/burst.yml", "  required: true", "  required: false");
        tick();
        assertFalse(text().plain().contains("ammo"), "no ammo line: " + text().plain());
    }

    @Test
    void goesAwayWithTheTurret() {
        tick();
        t.core.service().forget(turret);
        assertNull(text());
    }

    @Test
    void takingATurretAwaySweepsAroundItAlsoWhenNoTextWasShown() {
        assertNull(text(), "nothing shown yet");
        t.core.service().forget(turret);
        assertEquals(java.util.List.of(at), t.platform.forgottenTexts);
        assertEquals(java.util.List.of(at), t.platform.visuals.forgotten);
    }

    @Test
    void theUpkeepChecksLoadedTurretsForLeftovers() {
        t.platform.unloadedChunks.add("world:0:0");
        t.platform.runRepeating();
        assertTrue(t.platform.visuals.tidied.isEmpty(), "not in an unloaded chunk");
        t.platform.unloadedChunks.clear();
        t.platform.runRepeating();
        assertEquals(java.util.List.of(at), t.platform.visuals.tidied);
    }

    @Test
    void goesAwayWhenTheChunkUnloads() {
        tick();
        t.platform.unloadedChunks.add("world:0:0");
        tick();
        assertNull(text());
    }

    @Test
    void canBeSwitchedOff() {
        t.edit("config.yml", "display:\n  # Switches the floating text as a whole\n  enabled: true", "display:\n  # Switches the floating text as a whole\n  enabled: false");
        tick();
        assertTrue(t.platform.holograms.isEmpty());
    }

    @Test
    void stoppedTurretsCanBeHidden() {
        t.edit("config.yml", "hide-when-off: false", "hide-when-off: true");
        turret.settings().setEnabled(false);
        tick();
        assertNull(text());
        turret.settings().setEnabled(true);
        tick();
        assertNotNull(text());
    }

    @Test
    void onlyTheOwnerCanBeChosen() {
        t.edit("config.yml", "who-can-see: EVERYONE", "who-can-see: OWNER");
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        tick();
        assertFalse(text().visibleToAll);
        assertEquals(Set.of(bob.id, admin.id), text().shownTo);
        t.edit("config.yml", "admins-always-see: true", "admins-always-see: false");
        tick();
        assertEquals(Set.of(bob.id), text().shownTo);
        assertFalse(text().shownTo.contains(eve.id));
    }

    @Test
    void managersCanBeChosen() {
        t.edit("config.yml", "can-open-menu: false", "can-open-menu: true");
        t.edit("config.yml", "who-can-see: EVERYONE", "who-can-see: MANAGERS");
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        Mocks.TestPlayer sam = Mocks.player(t.platform, "Sam");
        TrustedList.add(turret, eve.id, "Eve");
        tick();
        assertTrue(text().shownTo.contains(eve.id));
        assertFalse(text().shownTo.contains(sam.id));
    }

    @Test
    void nearModeUsesTheDistance() {
        t.edit("config.yml", "show-when: ALWAYS", "show-when: NEAR");
        t.edit("config.yml", "  distance: 16\n", "  distance: 8\n");
        bob.at(5, 64, 0);
        Mocks.TestPlayer far = Mocks.player(t.platform, "Far").at(30, 64, 0);
        tick();
        assertEquals(Set.of(bob.id), text().shownTo);
        bob.at(20, 64, 0);
        far.at(1, 64, 1);
        tick();
        assertEquals(Set.of(far.id), text().shownTo);
    }

    @Test
    void lookingModeNeedsTheTurretInSight() {
        t.edit("config.yml", "show-when: ALWAYS", "show-when: LOOKING");
        tick();
        assertTrue(text().shownTo.isEmpty());
        t.platform.looking.put(bob.id, at);
        tick();
        assertEquals(Set.of(bob.id), text().shownTo);
        t.platform.looking.remove(bob.id);
        tick();
        assertTrue(text().shownTo.isEmpty());
    }

    @Test
    void lookingModeCountsTheUpperHalfOfALargeTurret() {
        t.edit("config.yml", "show-when: ALWAYS", "show-when: LOOKING");
        var upper = org.mockito.Mockito.mock(org.bukkit.entity.Interaction.class);
        t.platform.visuals.upperHalves.put(upper, t.core.turrets().at(at).id());
        org.mockito.Mockito.when(bob.player.getTargetEntity(org.mockito.ArgumentMatchers.anyInt())).thenReturn(upper);
        tick();
        assertEquals(Set.of(bob.id), text().shownTo);
    }

    @Test
    void theStyleIsASetting() {
        t.edit("config.yml", "  background: DEFAULT", "  background: \"#80000000\"");
        t.edit("config.yml", "  billboard: CENTER", "  billboard: VERTICAL");
        tick();
        assertFalse(text().style.useDefaultBackground());
        assertEquals(0x80000000, text().style.background());
        assertEquals("VERTICAL", text().style.billboard());
    }

    @Test
    void badSettingsAreReported() {
        t.edit("config.yml", "show-when: ALWAYS", "show-when: SOMETIMES");
        t.edit("config.yml", "  billboard: CENTER", "  billboard: SIDEWAYS");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("display.show-when")), t.core.problems().toString());
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("display.billboard")));
        tick();
        assertNotNull(text(), "falls back to working values");
    }

    @Test
    void stoppingAndReloadingClearTheTexts() {
        tick();
        t.core.reload();
        assertTrue(t.platform.holograms.isEmpty(), "reload starts over");
        tick();
        assertNotNull(text());
        t.core.stop();
        assertTrue(t.platform.holograms.isEmpty());
    }

    @Test
    void theTextFormatIsInTheLanguageFile() {
        t.edit("lang/en_us.yml", "    - \"<white>Owner: <yellow><owner>\"\n    - \"<health>\"\n    - \"<ammo>\"", "    - \"<owner>'s turret\"\n    - \"<ammo>\"");
        tick();
        assertTrue(text().plain().contains("Bob's turret"), text().plain());
    }
}
