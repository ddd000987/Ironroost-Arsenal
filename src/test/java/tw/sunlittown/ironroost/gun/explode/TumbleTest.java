package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How a thrown weapon is turned in the air, on the ground and when it lies still. */
class TumbleTest {

    static final Vector AHEAD = new Vector(0, 0, 1);

    static Vector3f top(Tumble t) {
        return t.turn().transform(new Vector3f(0, 1, 0));
    }

    static double degrees(Quaternionf a, Quaternionf b) {
        return Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(a.dot(b)))));
    }

    @Test
    void itTumblesForwardAndNoTwoThrowsAreTheSame() {
        Tumble a = new Tumble(1, AHEAD, 0.1, true), b = new Tumble(2, AHEAD, 0.1, true);
        Quaternionf before = a.turn();
        assertTrue(a.step(AHEAD, false, false, false));
        double spin = degrees(before, a.turn());
        assertTrue(spin >= 22 - 1e-3 && spin <= 34 + 1e-3, "spin " + spin);
        Quaternionf made = a.turn().mul(before.conjugate());
        if (made.w < 0) {
            made.set(-made.x, -made.y, -made.z, -made.w);
        }
        assertTrue(made.x > 0, "over the top towards where it flies (+z), not backwards");
        b.step(AHEAD, false, false, false);
        assertTrue(degrees(a.turn(), b.turn()) > 1);
    }

    @Test
    void aBounceSlowsTheSpin() {
        Tumble t = new Tumble(3, AHEAD, 0.1, true);
        t.step(AHEAD, false, false, false);
        Quaternionf q = t.turn();
        t.step(AHEAD, false, false, false);
        double before = degrees(q, t.turn());
        q = t.turn();
        t.step(new Vector(0, 0.2, -0.3), true, false, false);
        assertTrue(degrees(q, t.turn()) < before * 0.81);
    }

    @Test
    void itRollsOnItsSideAndEndsLyingDownForGood() {
        for (long seed = 0; seed < 50; seed++) {
            Tumble t = new Tumble(seed, AHEAD, 0.1, true);
            for (int i = 0; i < 9; i++) {
                t.step(AHEAD, false, false, false);
            }
            double speed = 0.13;
            for (int i = 0; i < 5; i++, speed *= 0.8) {
                t.step(AHEAD.clone().multiply(speed), false, true, false);
            }
            assertEquals(0, top(t).y, 0.02, "on its side by then");
            Vector3f length = top(t);
            assertTrue(Math.abs(length.x) > 0.85, "across the way it rolls: " + length);
            int shown = 0;
            for (int i = 0; i < 20; i++) {
                shown += t.step(new Vector(), false, false, true) ? 1 : 0;
            }
            assertEquals(0, top(t).y, 1e-3);
            assertTrue(shown <= 2, "nothing is sent for one that lies still: " + shown);
        }
    }

    @Test
    void oneThatStopsAtOnceFallsOnItsSide() {
        for (long seed = 0; seed < 50; seed++) {
            Tumble t = new Tumble(seed, new Vector(0, -1, 0), 0.1, true);
            for (int i = 0; i < 5; i++) {
                t.step(new Vector(), false, false, true);
            }
            assertEquals(0, top(t).y, 1e-3);
        }
    }

    @Test
    void aStickyOneStaysAsItHit() {
        Tumble t = new Tumble(5, AHEAD, 0.1, false);
        t.step(AHEAD, false, false, false);
        Quaternionf q = t.turn();
        assertFalse(t.step(new Vector(), true, false, true));
        assertEquals(0, degrees(q, t.turn()), 0.1);
    }
}
