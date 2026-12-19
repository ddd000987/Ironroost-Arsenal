package tw.sunlittown.ironroost.ammo;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tw.sunlittown.ironroost.core.UnitSnapshot;
import tw.sunlittown.ironroost.testkit.FakeDronePort;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;
import tw.sunlittown.turrets.model.Turret;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The rules of plan section 4 for the one ledger both kinds of unit use. Every case runs once with a turret's rounds
 * and once with a drone's: the ledger doesn't know which it holds, and neither may the result.
 */
class AmmoLedgerContractTest {

    static final AmmoItem ARROW = new AmmoItem("arrow", "ARROW", false, "", null, null, false, 1);
    static final AmmoItem SPECTRAL = new AmmoItem("spectral", "SPECTRAL_ARROW", false, "", null, null, false, 2);
    static final AmmoItem SHELL = new AmmoItem("shell", "IRON_NUGGET", true, "", null, null, true, 32);
    static final AmmoItem LIGHT = new AmmoItem("light", "IRON_NUGGET", true, "", null, null, false, 32);
    static final AmmoItem TNT = new AmmoItem("tnt", "TNT", false, "", null, null, false, 4);
    static final AmmoCatalog CATALOG = catalog(ARROW, SPECTRAL, SHELL, LIGHT, TNT);
    /** The burst turret's rules: arrow, spectral, shell, one round a shot. */
    static final AmmoRules BURST = new AmmoRules(true, List.of("arrow", "spectral", "shell"), false, 1, 32);

    static AmmoCatalog catalog(AmmoItem... items) {
        Map<String, AmmoItem> m = new LinkedHashMap<>();
        for (AmmoItem i : items) {
            m.put(i.id(), i);
        }
        return new AmmoCatalog(m);
    }

    /** Where the rounds live: in a turret, or in a drone. */
    enum Kind {
        TURRET, DRONE;

        AmmoAccount fresh() {
            if (this == TURRET) {
                Map<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
                for (TargetCategory c : TargetCategory.values()) {
                    targets.put(c, true);
                }
                Turret t = new Turret(UUID.randomUUID(), "burst", UUID.randomUUID(), "Bob", new BlockPos("world", 0, 64, 0), 1L, 1,
                        0, new TargetSettings(true, targets, Priority.CLOSEST));
                return t.ammoAccount();
            }
            FakeDronePort port = new FakeDronePort();
            return port.drone(port.add(UUID.randomUUID(), "machine_gun").unitId()).ammo;
        }
    }

    /** Section 4.1's example: 99 rounds from three sources, used up in order, only whole items of what went in come out. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    void theMixedSourcesExampleOfSectionFourOne(Kind kind) {
        AmmoAccount a = kind.fresh();
        AmmoLedger.grantFree(a, 32);
        assertEquals(AmmoLedger.Outcome.DONE, AmmoLedger.canDeposit(a, SHELL, 256, BURST, CATALOG));
        assertEquals(64, AmmoLedger.credit(a, SHELL, 2));
        assertEquals(3, AmmoLedger.credit(a, ARROW, 3));
        assertEquals(99, a.total());

        AmmoLedger.Reservation r = AmmoLedger.reserve(a, "shot-1", 36, BURST, CATALOG);
        assertNotNull(r);
        assertEquals(new AmmoLedger.Settled(36, 0), AmmoLedger.commit(a, r, 36));
        assertEquals(Map.of("shell", 63L), a.asMap(), "32 free, then 3 arrows, then 1 round of a shell");

        assertEquals(1, AmmoLedger.withdrawable(a, SHELL), "only one whole shell is left");
        assertEquals(0, AmmoLedger.withdrawable(a, ARROW), "the shell rounds can't come out as arrows");
        assertEquals(1, AmmoLedger.withdraw(a, SHELL, 5));
        assertEquals(31, a.total(), "31 rounds stay and can still be fired");
        assertEquals(31, AmmoLedger.usable(a, BURST, CATALOG));
        assertEquals(0, AmmoLedger.withdraw(a, SHELL, 1), "part of a shell never comes out");
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void freeRoundsNeverComeOutAndASetNumberCantTurnThemIntoItems(Kind kind) {
        AmmoAccount a = kind.fresh();
        AmmoLedger.grantFree(a, 10);
        AmmoLedger.credit(a, ARROW, 5);
        assertEquals(0, AmmoLedger.withdrawable(a, new AmmoItem(AmmoCatalog.FREE, "ARROW", false, "", null, null, false, 1)));
        assertTrue(AmmoLedger.setTotal(a, 12, BURST, CATALOG));
        assertEquals(Map.of(AmmoCatalog.FREE, 7L, "arrow", 5L), a.asMap(), "lowering takes free rounds first");
        assertTrue(AmmoLedger.setTotal(a, 100, BURST, CATALOG));
        assertEquals(95, a.get(AmmoCatalog.FREE), "raising adds free rounds");
        assertEquals(5, AmmoLedger.withdrawable(a, ARROW), "still only the 5 arrows put in");
        assertTrue(AmmoLedger.setTotal(a, 2, BURST, CATALOG));
        assertEquals(Map.of("arrow", 2L), a.asMap());
    }

    /** Section 4.3: set aside what the shots cost, pay for those really fired, give the rest back; never pay twice. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    void anActionPaysOnlyForWhatWasFired(Kind kind) {
        AmmoAccount a = kind.fresh();
        AmmoRules twoAShot = new AmmoRules(true, List.of("arrow"), false, 2, 0);
        AmmoLedger.credit(a, ARROW, 5);
        assertEquals(2, AmmoLedger.affordableShots(a, twoAShot, CATALOG));
        AmmoLedger.Reservation r = AmmoLedger.reserve(a, "volley", 4, twoAShot, CATALOG);
        assertEquals(5, a.total(), "setting aside takes nothing yet");
        assertEquals(1, AmmoLedger.usable(a, twoAShot, CATALOG), "but the rounds set aside can't be used twice");
        assertEquals(new AmmoLedger.Settled(2, 2), AmmoLedger.commit(a, r, 2), "one shell launched, the second failed");
        assertEquals(3, a.total());
        assertEquals(AmmoLedger.Settled.NONE, AmmoLedger.commit(a, r, 2), "ending it again changes nothing");
        assertEquals(3, a.total());
        assertNull(AmmoLedger.reserve(a, "too-much", 4, twoAShot, CATALOG), "never more than there is");
        assertNull(AmmoLedger.reserve(a, "nothing", 0, twoAShot, CATALOG));
        AmmoLedger.Reservation all = AmmoLedger.reserve(a, "all", 3, twoAShot, CATALOG);
        assertEquals(new AmmoLedger.Settled(3, 0), AmmoLedger.commit(a, all, 99), "never more than was set aside");
        assertEquals(0, a.total());
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void whileAnActionIsUnderWayNothingElseTouchesTheRounds(Kind kind) {
        AmmoAccount a = kind.fresh();
        AmmoLedger.credit(a, ARROW, 10);
        AmmoLedger.Reservation r = AmmoLedger.reserve(a, "volley", 3, BURST, CATALOG);
        assertTrue(a.busy());
        assertNull(AmmoLedger.reserve(a, "second", 1, BURST, CATALOG), "no second action on the same unit");
        assertEquals(0, AmmoLedger.withdraw(a, ARROW, 10), "no taking out");
        assertEquals(AmmoLedger.Outcome.BUSY, AmmoLedger.canDeposit(a, ARROW, 100, BURST, CATALOG), "no putting in");
        assertFalse(AmmoLedger.setTotal(a, 50, BURST, CATALOG), "no setting by command");
        assertThrows(IllegalStateException.class, () -> a.load(List.of()), "no reading it again from storage");
        AmmoLedger.release(a, r);
        assertFalse(a.busy());
        assertEquals(10, a.total(), "released, nothing paid");
        assertEquals(10, AmmoLedger.withdraw(a, ARROW, 10));
    }

    /** Section 4.1 point 4: rounds of a kind the unit doesn't take, or that is gone, are kept, not fired, not swapped. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    void roundsOfKindsItDoesntTakeAreKeptButNotFired(Kind kind) {
        AmmoAccount a = kind.fresh();
        a.load(List.of(new AmmoAccount.Entry("removed-kind", 50, true), new AmmoAccount.Entry("tnt", 8, true)));
        assertEquals(58, a.total());
        assertEquals(0, AmmoLedger.usable(a, BURST, CATALOG), "burst doesn't take tnt, and the other kind is gone");
        assertNull(AmmoLedger.reserve(a, "volley", 1, BURST, CATALOG));
        assertEquals(2, AmmoLedger.withdrawable(a, TNT), "the tnt put in can still come out as tnt");
        assertEquals(0, AmmoLedger.room(a, ARROW, 58), "kept rounds still fill the unit");

        AmmoRules everything = new AmmoRules(true, List.of(), true, 1, 0);
        assertEquals(8, AmmoLedger.usable(a, everything, CATALOG), "taking every kind still skips a kind that is gone");
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void theListDecidesTheOrderAndAcceptAllTakesThemAsTheyCameIn(Kind kind) {
        AmmoAccount a = kind.fresh();
        AmmoLedger.credit(a, TNT, 1);
        AmmoLedger.credit(a, ARROW, 2);
        AmmoRules arrowsThenTnt = new AmmoRules(true, List.of("arrow", "tnt"), false, 1, 0);
        AmmoLedger.commit(a, AmmoLedger.reserve(a, "x", 3, arrowsThenTnt, CATALOG), 3);
        assertEquals(Map.of("tnt", 3L), a.asMap(), "both arrows first, then one tnt round");

        AmmoAccount b = kind.fresh();
        AmmoLedger.credit(b, TNT, 1);
        AmmoLedger.credit(b, ARROW, 2);
        AmmoRules all = new AmmoRules(true, List.of(), true, 1, 0);
        assertTrue(all.accepts("tnt", CATALOG));
        assertFalse(all.accepts("removed-kind", CATALOG));
        AmmoLedger.commit(b, AmmoLedger.reserve(b, "x", 3, all, CATALOG), 3);
        assertEquals(Map.of("tnt", 1L, "arrow", 2L), b.asMap(), "with accept-all, in the order they came in");
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void countsNeverWrapAround(Kind kind) {
        AmmoAccount a = kind.fresh();
        AmmoItem huge = new AmmoItem("huge", "TNT", false, "", null, null, false, Long.MAX_VALUE / 2);
        assertThrows(ArithmeticException.class, () -> AmmoLedger.credit(a, huge, 3));
        assertEquals(0, a.total(), "a refused sum changes nothing");
        AmmoLedger.grantFree(a, Long.MAX_VALUE - 1);
        assertThrows(ArithmeticException.class, () -> AmmoLedger.grantFree(a, 5));
        assertEquals(Long.MAX_VALUE - 1, a.total());
        assertEquals(0, AmmoLedger.room(a, ARROW, 100), "over the capacity: no room, never a negative one");
        assertThrows(ArithmeticException.class, () -> AmmoAccount.of(List.of(new AmmoAccount.Entry("a", Long.MAX_VALUE, true),
                new AmmoAccount.Entry("b", 1, true))));
        assertThrows(IllegalArgumentException.class, () -> new AmmoAccount.Entry("a", -1, true));
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void takenDownItHandsOutOnceAndRoundsSetAsideCountAsFired(Kind kind) {
        AmmoAccount a = kind.fresh();
        AmmoLedger.grantFree(a, 10);
        AmmoLedger.credit(a, ARROW, 6);
        AmmoLedger.credit(a, SHELL, 1);
        AmmoLedger.Reservation r = AmmoLedger.reserve(a, "volley", 12, BURST, CATALOG); // 10 free + 2 arrows set aside
        List<AmmoAccount.Entry> out = AmmoLedger.close(a);
        assertEquals(List.of(new AmmoAccount.Entry("arrow", 4, true), new AmmoAccount.Entry("shell", 32, true)), out,
                "free rounds and rounds set aside don't come back");
        assertTrue(a.closed());
        assertEquals(0, a.total());
        assertEquals(List.of(), AmmoLedger.close(a), "a second take-down hands out nothing");
        assertEquals(AmmoLedger.Settled.NONE, AmmoLedger.commit(a, r, 12));
        assertEquals(AmmoLedger.Outcome.CLOSED, AmmoLedger.canDeposit(a, ARROW, 100, BURST, CATALOG));
        AmmoLedger.grantFree(a, 5);
        assertEquals(0, a.total(), "nothing goes into a unit that was taken down");
    }

    /** What the shared unit snapshot shows is the account itself (only the ledger changes it). */
    @org.junit.jupiter.api.Test
    void aDroneSnapshotShowsItsRounds() {
        FakeDronePort port = new FakeDronePort();
        UUID id = port.add(UUID.randomUUID(), "machine_gun").unitId();
        AmmoLedger.credit(port.drone(id).ammo, LIGHT, 2);
        UnitSnapshot s = port.snapshot(id).orElseThrow();
        assertEquals(64, s.ammo().total());
        assertEquals(64, s.ammo().get("light"));
    }
}
