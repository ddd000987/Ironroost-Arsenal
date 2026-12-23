package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.shoot.RecoilController;
import tw.sunlittown.ironroost.gun.shoot.RecoilSpec;

import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * G04 recoil (plan 9.2): the 20 ms step on the 50 ms server tick, and the view turns a shot and a held automatic gun
 * send (the aim climbs while firing and never sinks back by itself).
 */
class RecoilControllerTest {

    @TempDir
    Path dir;

    static final RecoilSpec RIFLE = new RecoilSpec(0.2f, 1.4f, 0.3f, 0.3f, 0.4f);

    /** Kicks with no randomness, to compare step by step. */
    static final RecoilSpec STEADY = new RecoilSpec(0f, 2f, 0f, 0f, 0.4f);

    @Test
    void everyTickHoldsTwoOrThreeTwentyMillisecondSteps() {
        int total = 0;
        for (long t = 1; t <= 20; t++) {
            int n = RecoilController.stepsInTick(t);
            assertTrue(n == 2 || n == 3, "tick " + t + ": " + n);
            total += n;
        }
        assertEquals(50, total, "a second of ticks runs the 50 steps WeaponMechanics runs in a second");
    }

    @Test
    void aShotKicksTheViewUpByItsWholeKickAndNeverBack() {
        RecoilController c = new RecoilController();
        c.shot(STEADY, new SplittableRandom(1));
        float[] first = c.advance(2);
        assertEquals(0f, first[0], 1e-6);
        assertEquals(2f * (1 - 0.6f * 0.6f), first[1], 1e-5, "two steps of smoothing 0.4");
        float pitch = first[1];
        for (int i = 0; i < 40; i++) {
            float up = c.advance(2)[1];
            assertTrue(up >= 0, "the view never sinks back: " + up);
            pitch += up;
        }
        assertEquals(2f, pitch, 1e-4, "it stays where the kick left it");
        assertTrue(c.settled());
    }

    @Test
    void theAimClimbsWhileFiringAndStaysThere() {
        RecoilController c = new RecoilController();
        SplittableRandom r = new SplittableRandom(7);
        float pitch = 0;
        for (long t = 1; t <= 100; t++) {
            if (t <= 40 && t % 2 == 0) {
                c.shot(RIFLE, r); // 10 shots a second for two seconds
            }
            float up = c.advance(RecoilController.stepsInTick(t))[1];
            assertTrue(up >= 0, "tick " + t + ": " + up);
            pitch += up;
        }
        assertEquals(20 * 1.4f, pitch, 20 * 0.3f, "twenty kicks");
        assertTrue(c.settled());
    }

    @Test
    void noRecoilTurnsNothingAndAResetForgetsTheRest() {
        RecoilController c = new RecoilController();
        c.shot(RecoilSpec.NONE, new SplittableRandom(1));
        assertEquals(0f, c.advance(3)[1]);
        assertTrue(c.settled());
        c.shot(STEADY, new SplittableRandom(1));
        c.reset();
        assertEquals(0f, c.advance(3)[1], "another gun in hand starts from zero");
    }

    @Test
    void aHeldRifleTurnsTheViewUpAndAnotherSlotStopsIt() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        assertEquals(30, s.rounds(), "the bundled rifle starts with a full magazine");
        for (int t = 0; t < 20; t++) {
            s.pull();
            s.tick();
        }
        List<String> turns = s.w.port().rotations;
        assertTrue(!turns.isEmpty(), "shots turn the view");
        float up = 0;
        for (String r : turns) {
            String[] p = r.split(":");
            assertEquals("Ann", p[0]);
            up += Float.parseFloat(p[2]);
        }
        assertTrue(up > 3f, "upwards: " + up);
        s.w.port().put(s.ann.player, 1, null);
        s.w.port().select(s.ann.player, 1);
        s.w.guns().slotChanged(s.ann.player, 1);
        int before = turns.size();
        s.ticks(20);
        assertEquals(before, turns.size(), "the rest of the kick is forgotten with the gun");
    }

    @Test
    void recoilIsReadFromTheGunFileWithDefaults() {
        GunWorld w = new GunWorld(dir, List.<String[]>of(new String[] {"rifle.yml", GunWorld.RIFLE}, new String[] {"kick.yml", """
                shoot:
                  mode: semi
                  recoil:
                    mean-y: 2.5
                    smoothing: 7
                reload:
                  magazine: 5
                  ammo: none
                """}));
        RecoilSpec r = w.type("kick").part(RecoilSpec.class);
        assertEquals(2.5f, r.meanY());
        assertEquals(0.5f, r.smoothing(), "a smoothing over 1 is a warning and the default 0.5");
        assertEquals(1.4f, w.type("rifle").part(RecoilSpec.class).meanY(),
                "the test rifle gets the bundled rifle's recoil (new keys are added to same-named files)");
        assertTrue(w.platform.warnings.stream().anyMatch(m -> m.contains("shoot.recoil.smoothing")), w.platform.warnings.toString());
    }
}
