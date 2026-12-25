package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The delay between shots when the gun in hand is changed: a gun keeps its own, and another gun waits for the shorter
 * of the two delays (so switching neither skips a slow gun's delay nor puts it on a quick one).
 */
class SwitchDelayTest {

    @TempDir
    Path dir;

    private static String gun(String shoot) {
        return """
                shoot: {%s, projectile-speed: 100, projectile: {range: 10, trail: ""}}
                reload:
                  magazine: 50
                  ammo: none
                """.formatted(shoot);
    }

    /** slow: one shot a second held down; brisk: eleven a second held down; heavy: 5 s between shots; tube: 1 s; quick: 2 ticks. */
    private ShotWorld world() {
        return new ShotWorld(dir,
                new String[] {"slow.yml", gun("mode: auto, shots-per-second: 1")},
                new String[] {"brisk.yml", gun("mode: auto, shots-per-second: 11")},
                new String[] {"heavy.yml", gun("mode: semi, delay-between-shots: 100")},
                new String[] {"tube.yml", gun("mode: semi, delay-between-shots: 20")},
                new String[] {"quick.yml", gun("mode: semi, delay-between-shots: 2")});
    }

    private static void select(ShotWorld s, int slot) {
        s.w.port().select(s.ann.player, slot);
        s.w.guns().keys().slotChanged(s.ann.player, slot);
    }

    /** One press of the shoot key; how many rounds it used. */
    private static int press(ShotWorld s) {
        int before = s.rounds();
        s.pull();
        return before - s.rounds();
    }

    @Test
    void releasingAndPressingAgainDoesNotSpeedUpASlowAutomaticGun() {
        ShotWorld s = world();
        s.hold("slow");
        assertEquals(1, press(s));
        s.ticks(10); // the key is let go
        assertEquals(0, press(s), "one a second");
        s.ticks(10);
        assertEquals(1, press(s));
    }

    @Test
    void switchingAwayAndBackDoesNotSkipTheDelayOfAnAutomaticGun() {
        ShotWorld s = world();
        s.w.hold(s.ann, "quick", 1);
        s.w.hold(s.ann, "slow", 0);
        assertEquals(1, press(s));
        select(s, 1);
        s.ticks(1);
        select(s, 0);
        assertEquals(0, press(s), "still its own second to wait");
        s.ticks(19);
        assertEquals(1, press(s));
    }

    @Test
    void aQuickShotDoesNotPutASlowGunsDelayOnTheNextGun() {
        ShotWorld s = world();
        s.w.hold(s.ann, "heavy", 1);
        s.w.hold(s.ann, "quick", 0);
        assertEquals(1, press(s));
        select(s, 1);
        s.ticks(2);
        assertEquals(1, press(s), "only the quick gun's two ticks carried over, not five seconds");
    }

    @Test
    void aSlowShotDoesNotPutItsDelayOnAQuickGun() {
        ShotWorld s = world();
        s.w.hold(s.ann, "quick", 1);
        s.w.hold(s.ann, "heavy", 0);
        assertEquals(1, press(s));
        select(s, 1);
        assertEquals(0, press(s));
        s.ticks(2);
        assertEquals(1, press(s));
    }

    @Test
    void twoSlowGunsCantTakeTurns() {
        ShotWorld s = world();
        s.w.hold(s.ann, "tube", 1);
        s.w.hold(s.ann, "tube", 0);
        assertEquals(1, press(s));
        select(s, 1);
        s.ticks(10);
        assertEquals(0, press(s), "the other one of the same kind waits too");
        s.ticks(10);
        assertEquals(1, press(s));
    }

    @Test
    void aQuickGunInBetweenDoesNotResetTheSlowGunsDelay() {
        ShotWorld s = world();
        s.w.hold(s.ann, "tube", 2);
        s.w.hold(s.ann, "quick", 1);
        s.w.hold(s.ann, "tube", 0);
        assertEquals(1, press(s));
        select(s, 1);
        s.ticks(2);
        assertEquals(1, press(s));
        select(s, 2);
        s.ticks(2);
        assertEquals(0, press(s), "4 ticks after the first tube shot");
        s.ticks(16);
        assertEquals(1, press(s));
    }

    /** 20 ticks / 11 isn't whole: changing guns every tick must not turn eleven shots a second into twenty. */
    @Test
    void switchingEveryTickDoesNotFireAnAutomaticGunFasterThanItsRate() {
        ShotWorld s = world();
        s.w.hold(s.ann, "quick", 1);
        s.w.hold(s.ann, "brisk", 0);
        int shots = 0;
        for (int tick = 0; tick < 20; tick++) {
            shots += press(s);
            select(s, 1);
            s.ticks(1);
            select(s, 0);
        }
        assertTrue(shots <= 11, shots + " shots in a second");
    }
}
