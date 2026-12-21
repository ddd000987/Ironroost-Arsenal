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
 * G04 recoil (plan 9.2): WeaponMechanics' RecoilController maths, its 20 ms step on the 50 ms server tick, and the view
 * turns a held automatic gun sends (plan 1.1 scenario 3: the aim climbs while firing and comes back after).
 */
class RecoilControllerTest {

    @TempDir
    Path dir;

    /** The AK-47's recoil, as the bundled rifle has it. */
    static final RecoilSpec RIFLE = new RecoilSpec(0.3f, 1.6f, 0.3f, 0.3f, 3.0f, 0.1f, 0.15f, 0.4f, 15.0f, 0.5f);

    /** Kicks with no randomness, to compare step by step. */
    static final RecoilSpec STEADY = new RecoilSpec(0f, 2f, 0f, 0f, 3f, 0.1f, 0.15f, 0.4f, 15f, 0.5f);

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
    void theStepsAreWeaponMechanicsSteps() {
        RecoilController c = new RecoilController();
        c.shot(STEADY, new SplittableRandom(1));
        // WeaponMechanics' accept(), worked out by hand for the first two steps
        float target = 2f, current = 0f, residual = 2f;
        float[] expected = new float[2];
        for (int i = 0; i < 2; i++) {
            float old = current;
            target *= 0.9f;
            current = current + (target - current) * 0.4f;
            float rec = residual * 0.5f;
            current = Math.abs(rec - current) <= 0.15f ? rec : current + Math.signum(rec - current) * 0.15f;
            expected[1] += (current - old) * 3f;
        }
        float[] turn = c.advance(2);
        assertEquals(0f, turn[0], 1e-6);
        assertEquals(expected[1], turn[1], 1e-5);
    }

    @Test
    void theAimClimbsWhileFiringAndComesBackAfter() {
        RecoilController c = new RecoilController();
        SplittableRandom r = new SplittableRandom(7);
        float pitch = 0, peak = 0, yaw = 0;
        for (long t = 1; t <= 100; t++) {
            if (t <= 40 && t % 2 == 0) {
                c.shot(RIFLE, r); // 10 shots a second for two seconds
            }
            float[] turn = c.advance(RecoilController.stepsInTick(t));
            pitch += turn[1];
            yaw += turn[0];
            peak = Math.max(peak, pitch);
        }
        assertTrue(peak > 5f, "the aim climbs: " + peak);
        assertTrue(pitch < peak * 0.3f, "and comes most of the way back: " + pitch + " of " + peak);
        assertTrue(Math.abs(yaw) < peak, "the sideways pull is smaller: " + yaw);
        assertTrue(c.settled());
    }

    @Test
    void theBuildUpStopsAtMaxAccumulation() {
        RecoilSpec big = new RecoilSpec(0f, 10f, 0f, 0f, 1f, 0f, 0f, 1f, 15f, 0f);
        RecoilController c = new RecoilController();
        for (int i = 0; i < 10; i++) {
            c.shot(big, new SplittableRandom(1));
        }
        float[] turn = c.advance(1); // smoothing 1: the view jumps to the target at once
        assertEquals(15f, turn[1], 1e-4, "at most max-accumulation degrees (times speed 1)");
    }

    @Test
    void noRecoilTurnsNothingAndAResetForgetsTheBuildUp() {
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
        assertEquals(before, turns.size(), "the build-up is forgotten with the gun (WeaponMechanics' hard reset)");
    }

    @Test
    void recoilIsReadFromTheGunFileWithWeaponMechanicsDefaults() {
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
        assertEquals(1f, r.speed(), "Speed defaults to 1");
        assertEquals(0.5f, r.smoothing(), "a smoothing out of 0 to 1 is a warning and the default 0.5");
        assertEquals(15f, w.type("rifle").part(RecoilSpec.class).maxAccumulation(),
                "the test rifle gets the bundled rifle's recoil (new keys are added to same-named files)");
        assertTrue(w.platform.warnings.stream().anyMatch(m -> m.contains("shoot.recoil.smoothing")), w.platform.warnings.toString());
    }
}
