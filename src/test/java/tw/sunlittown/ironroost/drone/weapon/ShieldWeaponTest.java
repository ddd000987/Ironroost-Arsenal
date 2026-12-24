package tw.sunlittown.ironroost.drone.weapon;

import org.junit.jupiter.api.Test;
import tw.sunlittown.turrets.testkit.FakeActions.Potion;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What a shield gives, and what it costs. */
class ShieldWeaponTest {

    private final FakeShot shot = new FakeShot();

    @Test
    void everyTargetGetsHeartsAndResistanceForOnePayment() {
        var a = shot.target(1, 64, 0);
        var b = shot.target(2, 64, 0);
        shot.extra.put("shield-seconds", 6.0);
        shot.extra.put("absorption-level", 2.0);
        assertEquals(2, new ShieldWeapon().fire(shot));
        assertEquals(1, shot.fired);
        assertEquals(1, shot.shootEffects);
        assertEquals(List.of(new Potion(a.entity, "ABSORPTION", 120, 1), new Potion(a.entity, "RESISTANCE", 120, 0),
                new Potion(b.entity, "ABSORPTION", 120, 1), new Potion(b.entity, "RESISTANCE", 120, 0)), shot.actions.potions);
        assertTrue(shot.strikes.isEmpty());
    }

    @Test
    void anEffectAtLevelNothingIsNotGiven() {
        shot.target(1, 64, 0);
        shot.extra.put("absorption-level", 0.0);
        new ShieldWeapon().fire(shot);
        assertEquals(List.of("RESISTANCE"), shot.actions.potions.stream().map(Potion::effect).toList());
    }

    @Test
    void withNobodyThereNothingIsPaid() {
        assertEquals(0, new ShieldWeapon().fire(shot));
        assertEquals(0, shot.fired);
    }
}
