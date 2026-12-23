package tw.sunlittown.ironroost.drone.weapon;

import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.weapon.StatValues;

import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** The share of a hit the shield takes. */
class ShieldWeaponTest {

    private static final double[] NUMBERS = {Double.NaN, Double.NEGATIVE_INFINITY, -3, -0.0, 0, 0.4, 1, 7, 1e300,
            Double.POSITIVE_INFINITY};

    @Test
    void theShareStaysBetweenNothingAndAllOfTheHit() {
        SplittableRandom random = new SplittableRandom(3);
        for (double min : NUMBERS) {
            for (double max : NUMBERS) {
                for (int i = 0; i < 20; i++) {
                    double share = new ShieldWeapon().share(new StatValues(8, min, max, 1, 20, 1, 1, Map.of()), random);
                    assertTrue(share >= 0 && share <= 1, min + " to " + max + ": " + share);
                }
            }
        }
    }

    @Test
    void itIsRolledBetweenTheNumbersOfTheLevel() {
        SplittableRandom random = new SplittableRandom(3);
        for (int i = 0; i < 100; i++) {
            double share = new ShieldWeapon().share(new StatValues(8, 0.2, 0.5, 1, 20, 1, 1, Map.of()), random);
            assertTrue(share >= 0.2 && share <= 0.5, "" + share);
        }
    }

    @Test
    void firingDoesNothing() {
        FakeShot shot = new FakeShot();
        shot.target(3, 64, 0);
        assertEquals(0, new ShieldWeapon().fire(shot));
        assertEquals(0, shot.fired);
        assertEquals(0, shot.shootEffects);
        assertTrue(shot.strikes.isEmpty() && shot.launched.isEmpty());
    }
}
