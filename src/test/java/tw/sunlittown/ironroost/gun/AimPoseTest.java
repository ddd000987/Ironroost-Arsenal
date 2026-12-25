package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code guns.aim-pose}: while a player aims, clients show both arms out in front and the gun's {@code _raised} model;
 * every way a zoom can end puts both back. Clicking with a gun doesn't swing the arm.
 */
class AimPoseTest {

    @TempDir
    Path dir;

    private static final List<String> PLAIN = List.of("ironroost:pistol");
    private static final List<String> RAISED = List.of("ironroost:pistol", "raised");

    private ReloadWorld world(String guns) {
        try {
            Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n" + guns);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return new ReloadWorld(dir);
    }

    private static ReloadWorld aiming(ReloadWorld r) {
        r.hold("pistol");
        r.tick();
        scopeKey(r);
        r.tick();
        return r;
    }

    private static void scopeKey(ReloadWorld r) {
        r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK);
    }

    private static List<String> strings(ReloadWorld r) {
        return r.w.port().stringsOf(r.w.port().itemAt(r.ann.player, 0));
    }

    private static void assertAiming(ReloadWorld r) {
        assertEquals(List.of("Ann:true"), r.w.port().poses);
        assertEquals(RAISED, strings(r));
    }

    private static void assertBack(ReloadWorld r) {
        assertEquals(List.of("Ann:true", "Ann:false"), r.w.port().poses);
        assertEquals(PLAIN, strings(r));
    }

    @Test
    void aimingRaisesTheGunAndZoomingOutLowersIt() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        r.tick();
        assertTrue(r.w.port().poses.isEmpty());
        assertTrue(r.w.port().modelChanges.isEmpty(), "holding a gun changes nothing on it");
        aiming(r);
        assertAiming(r);
        scopeKey(r);
        r.tick();
        assertBack(r);
    }

    @Test
    void thePoseIsSentAgainWhileAimingAndOnlyThen() {
        ReloadWorld r = aiming(new ReloadWorld(dir));
        r.w.port().posesKept = 0;
        r.w.port().posesKeptForAll = 0;
        r.ticks(20);
        assertEquals(20, r.w.port().posesKept);
        assertEquals(2, r.w.port().posesKeptForAll, "to those who came near, twice a second");
        assertAiming(r);
        scopeKey(r);
        r.tick();
        r.w.port().posesKept = 0;
        r.ticks(5);
        assertEquals(0, r.w.port().posesKept);
    }

    @Test
    void aReloadEndsThePose() {
        ReloadWorld r = aiming(new ReloadWorld(dir));
        r.ammo("pistol-round", 10);
        r.ticks(10);
        r.pull();
        r.reloadKey();
        r.tick();
        assertBack(r);
    }

    @Test
    void anotherSlotLeavingAndStoppingEndThePose() {
        ReloadWorld slot = aiming(new ReloadWorld(dir));
        slot.w.guns().keys().slotChanged(slot.ann.player, 3);
        assertBack(slot);

        ReloadWorld quit = aiming(new ReloadWorld(dir));
        quit.w.guns().playerLeft(quit.ann.player);
        assertBack(quit);

        ReloadWorld stop = aiming(new ReloadWorld(dir));
        stop.w.guns().stop();
        assertBack(stop);
    }

    @Test
    void deathEndsThePose() {
        ReloadWorld r = aiming(new ReloadWorld(dir));
        r.w.guns().hands().died(r.ann.player, new java.util.ArrayList<>());
        assertBack(r);
    }

    @Test
    void switchedOffNothingIsShown() {
        ReloadWorld r = aiming(world("  aim-pose: false\n"));
        r.ticks(12);
        assertTrue(r.holder().zooming());
        assertTrue(r.w.port().poses.isEmpty());
        assertEquals(0, r.w.port().posesKept);
        assertEquals(PLAIN, strings(r));
    }

    @Test
    void withStateModelsTheRaisedModelIsUsedInsteadOfTheAimedOne() {
        assertAiming(aiming(world("  resource-pack:\n    state-models: true\n")));
        assertEquals(List.of("ironroost:pistol", "aim"),
                strings(aiming(world("  aim-pose: false\n  resource-pack:\n    state-models: true\n"))));
    }

    @Test
    void clicksWithAGunDontSwingTheArmButAKnifeStillStabs() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        r.tick();
        assertTrue(r.w.port().stillArms.contains(r.memory().gunId()));
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir);
        ReloadWorld knife = new ReloadWorld(dir);
        knife.hold("knife");
        knife.tick();
        assertTrue(knife.w.port().stillArms.isEmpty());
    }

    @Test
    void everyBundledGunWithAScopeHasARaisedModel() {
        ReloadWorld r = new ReloadWorld(dir);
        int scoped = 0;
        for (GunType t : r.w.guns().registry().types()) {
            if (t.scope().hasScope()) {
                scoped++;
                String file = "/resourcepack/assets/ironroost/models/item/gun/" + t.item().model() + "_raised.json";
                assertNotNull(getClass().getResource(file), file);
            }
        }
        assertEquals(10, scoped);
    }
}
