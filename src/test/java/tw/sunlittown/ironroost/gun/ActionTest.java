package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.reload.ActionType;
import tw.sunlittown.ironroost.gun.reload.ReloadPhase;
import tw.sunlittown.ironroost.gun.reload.ReloadPlan;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static tw.sunlittown.ironroost.gun.reload.ReloadPhase.*;

/** The gun's action (WeaponMechanics' firearm actions): slide, pump, lever, revolver. */
class ActionTest {

    @TempDir
    Path dir;

    @Test
    void theStepsOfAReloadFollowTheAction() {
        List<ReloadPhase> load = List.of(LOAD);
        List<ReloadPhase> openLoadClose = List.of(OPEN, LOAD, CLOSE);
        List<ReloadPhase> loadClose = List.of(LOAD, CLOSE);
        assertEquals(load, ReloadPlan.phases(ActionType.NONE, false, true));
        assertEquals(load, ReloadPlan.phases(ActionType.SLIDE, false, false), "rounds left: the slide stays closed");
        assertEquals(openLoadClose, ReloadPlan.phases(ActionType.SLIDE, false, true));
        assertEquals(loadClose, ReloadPlan.phases(ActionType.SLIDE, true, true), "locked back: no need to open");
        assertEquals(openLoadClose, ReloadPlan.phases(ActionType.LEVER, false, true));
        assertEquals(List.of(LOAD, OPEN, CLOSE), ReloadPlan.phases(ActionType.PUMP, false, true), "load, then pump");
        assertEquals(load, ReloadPlan.phases(ActionType.PUMP, false, false));
        assertEquals(openLoadClose, ReloadPlan.phases(ActionType.REVOLVER, false, false), "a revolver always opens");
        assertEquals(List.of(OPEN, CLOSE), ReloadPlan.cycle());
    }

    @Test
    void aSlideLocksOpenOnTheLastRoundAndTheReloadDoesNotOpenItAgain() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(1);
        r.ammo("rifle-round", 64);
        r.pull();
        assertEquals(0, r.memory().magazine());
        assertTrue(r.holder().actionOpen(r.memory().gunId()), "the slide locked back");
        r.ticks(3);
        r.reloadKey();
        r.ticks(56);
        assertEquals(0, r.memory().magazine());
        r.tick();
        assertEquals(30, r.memory().magazine(), "loaded after 57 ticks: no opening step");
        r.ticks(8);
        assertFalse(r.holder().reloading());
        assertFalse(r.holder().actionOpen(r.memory().gunId()));
    }

    @Test
    void thePumpIsWorkedAsOftenAsTheGunSaysAndNoShotGoesOffMeanwhile() throws Exception {
        ReloadWorld r = new ReloadWorld(dir);
        GunShopTest.edit(dir, "guns/shotgun.yml", "  frequency: 1", "  frequency: 2");
        GunShopTest.edit(dir, "guns/shotgun.yml", "delay-between-shots: 14", "delay-between-shots: 7");
        r.w.core.turrets().reload();
        r.hold("shotgun");
        r.pull();
        assertEquals(7, r.memory().magazine());
        assertNull(r.holder().job(), "frequency 2: not after the first shot");
        r.ticks(7);
        r.pull();
        assertEquals(6, r.memory().magazine());
        assertNotNull(r.holder().job(), "the pump is worked");
        r.ticks(7);
        r.pull();
        assertEquals(6, r.memory().magazine(), "no shot while pumping");
        r.ticks(7);
        assertNull(r.holder().job());
        r.pull();
        assertEquals(5, r.memory().magazine());
    }

    @Test
    void theBundledShotgunIsPumpedAfterEveryShot() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun");
        r.pull();
        assertEquals(7, r.memory().magazine());
        assertNotNull(r.holder().job(), "the pump is worked");
        r.ticks(13);
        r.pull();
        assertEquals(7, r.memory().magazine(), "not ready yet");
        r.tick();
        r.pull();
        assertEquals(6, r.memory().magazine(), "ready again after 14 ticks, the pump takes no extra time");
    }

    @Test
    void aLeverIsWorkedAfterEveryShot() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("lever");
        r.pull();
        assertEquals(4, r.memory().magazine());
        r.tick();
        r.pull();
        assertEquals(4, r.memory().magazine(), "the lever is still being worked");
        r.ticks(7);
        r.pull();
        assertEquals(3, r.memory().magazine());
    }

    @Test
    void aRevolverOpensOnEveryReload() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("wheelgun");
        r.setItemMagazine(3);
        r.ammo("pistol-round", 10);
        r.reloadKey();
        r.ticks(14);
        assertEquals(3, r.memory().magazine(), "the cylinder opens first (5 ticks)");
        r.tick();
        assertEquals(6, r.memory().magazine());
        r.ticks(5);
        assertFalse(r.holder().reloading());
    }

    @Test
    void anActionLeftOpenOnALoadedGunIsClosedBeforeItFires() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(1);
        r.ammo("rifle-round", 64);
        r.pull(); // locks open
        r.ticks(3);
        r.reloadKey();
        r.ticks(58); // loaded, the slide not yet closed
        assertEquals(30, r.memory().magazine());
        r.w.port().select(r.ann.player, 1);
        r.w.guns().keys().slotChanged(r.ann.player, 1);
        r.w.port().select(r.ann.player, 0);
        r.w.guns().keys().slotChanged(r.ann.player, 0);
        assertNull(r.holder().job(), "taking the gun out of hand ended the reload");
        assertTrue(r.holder().actionOpen(r.memory().gunId()));
        r.pull();
        assertEquals(30, r.memory().magazine(), "the first pull closes the slide");
        r.ticks(8);
        r.pull();
        assertEquals(29, r.memory().magazine());
    }
}
