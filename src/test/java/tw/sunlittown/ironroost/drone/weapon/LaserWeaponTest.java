package tw.sunlittown.ironroost.drone.weapon;

import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.combat.DamageResult;

import static org.junit.jupiter.api.Assertions.*;

/** The laser's push. */
class LaserWeaponTest {

    private static FakeShot shot() {
        FakeShot shot = new FakeShot();
        shot.target(5, 64, 0);
        return shot;
    }

    @Test
    void withoutTheSettingNobodyIsPushed() {
        FakeShot shot = shot();
        new LaserWeapon().fire(shot);
        assertEquals(1, shot.strikes.size());
        assertEquals(1, shot.fired);
        assertEquals(1, shot.beams, "one beam");
        assertTrue(shot.actions.pushes.isEmpty());
    }

    @Test
    void aLevelSwitchesThePushOnAndAnotherOffAgain() {
        FakeShot shot = shot();
        shot.settings.set("laser.push", 0);
        shot.extra.put("push", 0.3);
        new LaserWeapon().fire(shot);
        assertEquals(1, shot.actions.pushes.size());
        assertEquals(0.3, shot.actions.pushes.getFirst().strength());
        assertSame(shot.targets.getFirst(), shot.actions.pushes.getFirst().target());

        FakeShot off = shot();
        off.settings.set("laser.push", 0.5);
        off.extra.put("push", 0.0);
        new LaserWeapon().fire(off);
        assertTrue(off.actions.pushes.isEmpty());
    }

    @Test
    void onlyAHitTheServerDealtPushes() {
        for (DamageResult none : new DamageResult[] {DamageResult.CANCELLED, DamageResult.UNKNOWN}) {
            FakeShot shot = shot();
            shot.settings.set("laser.push", 0.5);
            shot.outcome = none;
            new LaserWeapon().fire(shot);
            assertEquals(1, shot.fired, "the shot itself is paid for");
            assertTrue(shot.actions.pushes.isEmpty(), none.toString());
        }
        FakeShot missed = shot();
        missed.settings.set("laser.push", 0.5);
        missed.accuracy = 0;
        new LaserWeapon().fire(missed);
        assertEquals(1, missed.fired);
        assertTrue(missed.strikes.isEmpty());
        assertTrue(missed.actions.pushes.isEmpty());
    }
}
