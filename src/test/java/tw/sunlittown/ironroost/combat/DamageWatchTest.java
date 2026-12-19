package tw.sunlittown.ironroost.combat;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Telling a dealt hit from a cancelled or unknown one (plan 3.2 DamageGateway, 5.3). */
class DamageWatchTest {

    final UUID zombie = UUID.randomUUID(), owner = UUID.randomUUID();

    @Test
    void theEventForTheTargetDecides() {
        DamageWatch w = new DamageWatch();
        w.begin(zombie);
        w.observe(zombie, false, 3.5);
        assertEquals(DamageResult.dealt(3.5), w.end(false));
        w.begin(zombie);
        w.observe(zombie, true, 0);
        assertEquals(DamageOutcome.CANCELLED, w.end(false).outcome());
        w.begin(zombie);
        w.observe(zombie, false, 20);
        assertEquals(DamageOutcome.KILLED, w.end(true).outcome());
        assertFalse(w.watching());
    }

    @Test
    void noEventMeansUnknownNeverDealt() {
        DamageWatch w = new DamageWatch();
        w.begin(zombie);
        DamageResult r = w.end(false);
        assertEquals(DamageOutcome.UNKNOWN, r.outcome());
        assertFalse(r.landed());
        assertFalse(r.effective(), "nothing that follows a hit may happen");
        assertEquals(0, r.finalDamage());
    }

    @Test
    void damageToSomeoneElseDuringTheHitIsNotTheHit() {
        DamageWatch w = new DamageWatch();
        w.begin(zombie);
        w.observe(owner, false, 2); // thorns on the attacker
        assertEquals(DamageOutcome.UNKNOWN, w.end(false).outcome());
        // a nested hit on another target while the first is open
        w.begin(zombie);
        w.begin(owner);
        w.observe(owner, true, 0);
        w.observe(zombie, false, 4); // the outer target's event arrives while the inner hit is newest: not taken
        assertEquals(DamageOutcome.CANCELLED, w.end(false).outcome());
        w.observe(zombie, false, 4);
        assertEquals(DamageResult.dealt(4), w.end(false));
    }

    @Test
    void eventsWithNoOpenHitAreIgnored() {
        DamageWatch w = new DamageWatch();
        w.observe(zombie, true, 0);
        assertFalse(w.watching());
        assertEquals(DamageOutcome.UNKNOWN, w.end(false).outcome());
    }

    @Test
    void aCancelledOrUnknownResultNeverCarriesDamage() {
        assertEquals(0, new DamageResult(DamageOutcome.CANCELLED, 7).finalDamage());
        assertTrue(DamageResult.NONE.effective());
        assertFalse(DamageResult.NONE.landed());
    }
}
