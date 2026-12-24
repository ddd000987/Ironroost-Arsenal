package tw.sunlittown.ironroost.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tw.sunlittown.ironroost.testkit.FakeDronePort;
import tw.sunlittown.ironroost.turret.TurretAdapter;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The same cases, run once against turrets (through {@link TurretAdapter}) and once against drones (through
 * {@link FakeDronePort}). Anything shared code relies on about units belongs here, so both kinds keep it.
 */
class UnitPortContractTest {

    @TempDir
    Path dir;

    /** What a test needs from one kind of unit, beyond the port itself. */
    interface Fixture {
        UnitPort port();

        /** A new, working unit of this type for this owner. */
        UnitRef create(UUID owner, String typeId);

        /** Changes the unit's level the way the game would, without the port. */
        void raiseLevelOutsidePort(UUID unit);

        /** Leaves the unit in place but unable to act (turret block gone, drone parked). */
        void disable(UUID unit);

        /** Takes the unit away for good. */
        void remove(UUID unit);

        /** The world new units are made in. */
        String world();
    }

    static final class TurretFixture implements Fixture {
        final TestCore t;
        final TurretAdapter adapter;
        final Mocks.TestPlayer player;
        int next;

        TurretFixture(Path dir) {
            t = new TestCore(dir);
            adapter = new TurretAdapter(t.core);
            player = Mocks.player(t.platform, "Owner");
        }

        public UnitPort port() { return adapter; }

        public UnitRef create(UUID owner, String typeId) {
            BlockPos pos = TestCore.pos(10 * next++, 64, 0);
            Turret turret = t.placeType(player, typeId, pos);
            // the fake player's id is fixed; the contract only needs a stable owner, so check it maps through
            return adapter.snapshot(turret.id()).orElseThrow().ref();
        }

        public void raiseLevelOutsidePort(UUID unit) {
            t.core.turrets().byId(unit).setLevel(2);
        }

        public void disable(UUID unit) {
            t.platform.putBlock(t.core.turrets().byId(unit).pos(), "AIR");
        }

        public void remove(UUID unit) {
            Turret turret = t.core.turrets().byId(unit);
            assertTrue(t.core.service().pickUp(player.player, turret));
        }

        public String world() { return TestCore.pos(0, 0, 0).world(); }
    }

    static final class DroneFixture implements Fixture {
        final FakeDronePort port = new FakeDronePort();

        public UnitPort port() { return port; }
        public UnitRef create(UUID owner, String typeId) { return port.add(owner, typeId); }
        public void raiseLevelOutsidePort(UUID unit) { port.edit(unit, d -> d.level = 2); }
        public void disable(UUID unit) { port.edit(unit, d -> d.summoned = false); }
        public void remove(UUID unit) { port.remove(unit); }
        public String world() { return "world"; }
    }

    /**
     * Drones run twice: the fake port (the contract as first written for M03) and the real drone side of the whole
     * plugin on a fake server (M09).
     */
    enum Impl {
        TURRET(UnitKind.TURRET), FAKE_DRONE(UnitKind.DRONE), DRONE(UnitKind.DRONE);

        final UnitKind kind;

        Impl(UnitKind kind) {
            this.kind = kind;
        }
    }

    /**
     * Real drones: a unit is a drone a player owns and has out. Drones have no siege type; the machine gun stands in
     * for "a type that may aim at the farthest target". Disabling puts it away; removing it is its owner leaving.
     */
    static final class RealDroneFixture implements Fixture {
        final tw.sunlittown.turrets.testkit.FakePlatform platform;
        final tw.sunlittown.ironroost.IronroostCore core;
        final Map<UUID, Mocks.TestPlayer> owners = new java.util.HashMap<>();
        int next;

        RealDroneFixture(Path dir) {
            platform = new tw.sunlittown.turrets.testkit.FakePlatform(dir);
            core = new tw.sunlittown.ironroost.IronroostCore(platform, new java.util.SplittableRandom(1));
            core.start();
        }

        public UnitPort port() { return core.units().port(UnitKind.DRONE).orElseThrow(); }

        public UnitRef create(UUID owner, String typeId) {
            String type = typeId.equals("siege") ? "machine_gun" : typeId;
            Mocks.TestPlayer p = new Mocks.TestPlayer("Owner" + next++, owner);
            p.with(Mocks.DEFAULT_PERMS);
            platform.players.put(owner, p.player);
            core.playerJoined(owner);
            owners.put(owner, p);
            assertTrue(core.drones().unlock(p.player, type).ok());
            assertTrue(core.drones().summon(p.player, type).ok());
            var d = core.drones().player(owner).drone(type);
            return port().snapshot(d.id()).orElseThrow().ref();
        }

        private Mocks.TestPlayer ownerOf(UUID unit) {
            for (Mocks.TestPlayer p : owners.values()) {
                var s = core.drones().player(p.id);
                if (s != null && s.drones().stream().anyMatch(d -> d.id().equals(unit))) {
                    return p;
                }
            }
            throw new AssertionError("no owner for " + unit);
        }

        private tw.sunlittown.ironroost.drone.Drone drone(UUID unit) {
            Mocks.TestPlayer p = ownerOf(unit);
            return core.drones().player(p.id).drones().stream().filter(d -> d.id().equals(unit)).findFirst().orElseThrow();
        }

        public void raiseLevelOutsidePort(UUID unit) { drone(unit).setLevel(2); }

        public void disable(UUID unit) { core.drones().deactivate(ownerOf(unit).player); }

        public void remove(UUID unit) {
            Mocks.TestPlayer p = ownerOf(unit);
            core.playerLeft(p.id);
            platform.players.remove(p.id);
        }

        public String world() { return "world"; }
    }

    Fixture fixture(Impl impl) {
        return switch (impl) {
            case TURRET -> new TurretFixture(dir);
            case FAKE_DRONE -> new DroneFixture();
            case DRONE -> new RealDroneFixture(dir);
        };
    }

    UnitRef make(Fixture f) {
        return f.create(UUID.randomUUID(), "healing");
    }

    UnitSnapshot snap(Fixture f, UnitRef ref) {
        return f.port().snapshot(ref.unitId()).orElseThrow();
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void aNewUnitShowsWhoItIsAndStartsHealthy(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        UnitSnapshot s = snap(f, ref);
        assertEquals(impl.kind, f.port().kind());
        assertEquals(ref, s.ref());
        assertEquals(impl.kind, s.ref().kind());
        assertEquals("healing", s.ref().typeId());
        assertTrue(s.revision() >= 1);
        assertEquals(1, s.level());
        assertTrue(s.enabled());
        assertTrue(s.maxHp() > 0);
        assertEquals(s.maxHp(), s.hp());
        assertEquals(0, s.wear());
        assertEquals(s.ammo().rounds().values().stream().mapToLong(Long::longValue).sum(), s.ammo().total());
        assertTrue(f.port().units().contains(ref));
        for (String k : s.traits().keySet()) {
            assertFalse(UnitSnapshot.Traits.isCore(k), k);
        }
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void readingTwiceWithoutAChangeGivesTheSameRevision(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        UnitSnapshot a = snap(f, ref);
        UnitSnapshot b = snap(f, ref);
        assertEquals(a, b);
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void anUnknownUnitHasNothingAndTakesNoChange(Impl impl) {
        Fixture f = fixture(impl);
        UUID nobody = UUID.randomUUID();
        assertTrue(f.port().snapshot(nobody).isEmpty());
        assertTrue(f.port().origin(nobody).isEmpty());
        assertFalse(f.port().isOperational(nobody));
        assertEquals(ChangeResult.Status.GONE, f.port().applyChange(nobody, 1, UnitChange.builder().level(2).build()).status());
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void aChangeAtTheCurrentRevisionIsAppliedWhole(Impl impl) {
        Fixture f = fixture(impl);
        // a type that may aim at the farthest target (a healing turret only picks the weakest)
        UnitRef ref = f.create(UUID.randomUUID(), "siege");
        UnitSnapshot before = snap(f, ref);
        double half = before.maxHp() / 2;
        ChangeResult r = f.port().applyChange(ref.unitId(), before.revision(), UnitChange.builder()
                .level(2).enabled(false).hp(half).wear(5)
                .targets(new TargetPrefs(Map.of("players", true), "farthest"))
                .trait("note", "hello")
                .build());
        assertEquals(ChangeResult.Status.APPLIED, r.status(), r.reason());
        UnitSnapshot after = snap(f, ref);
        assertEquals(after, r.snapshot());
        assertTrue(after.revision() > before.revision());
        assertEquals(2, after.level());
        assertFalse(after.enabled());
        assertEquals(half, after.hp(), 0.01);
        assertEquals(impl == Impl.DRONE ? 0 : 5, after.wear(), "drones have none");
        assertTrue(after.targets().targets("players"));
        assertEquals(before.targets().targets("monsters"), after.targets().targets("monsters"),
                "groups the change doesn't name stay as they were");
        assertEquals("farthest", after.targets().priority());
        assertEquals("hello", after.traits().get("note"));
        assertEquals(before.ammo(), after.ammo(), "a unit change never touches ammo");
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void aChangeThatChangesNothingKeepsTheRevision(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        UnitSnapshot before = snap(f, ref);
        ChangeResult r = f.port().applyChange(ref.unitId(), before.revision(), UnitChange.builder().level(1).enabled(true).build());
        assertTrue(r.applied());
        assertEquals(before.revision(), r.snapshot().revision());
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void anOldRevisionIsRefusedAndChangesNothing(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        long old = snap(f, ref).revision();
        assertTrue(f.port().applyChange(ref.unitId(), old, UnitChange.builder().level(2).build()).applied());
        ChangeResult late = f.port().applyChange(ref.unitId(), old, UnitChange.builder().level(3).enabled(false).build());
        assertEquals(ChangeResult.Status.STALE, late.status());
        assertEquals(snap(f, ref), late.snapshot(), "a refusal hands back the newest state");
        assertEquals(2, snap(f, ref).level());
        assertTrue(snap(f, ref).enabled());
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void aChangeMadeOutsideThePortMakesTheOldRevisionStale(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        UnitSnapshot seen = snap(f, ref);
        f.raiseLevelOutsidePort(ref.unitId());
        ChangeResult r = f.port().applyChange(ref.unitId(), seen.revision(), UnitChange.builder().enabled(false).build());
        assertEquals(ChangeResult.Status.STALE, r.status());
        assertTrue(r.snapshot().revision() > seen.revision());
        assertEquals(2, r.snapshot().level());
        assertTrue(snap(f, ref).enabled());
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void snapshotsCanNotBeChangedAndDoNotFollowTheUnit(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        UnitSnapshot s = snap(f, ref);
        assertThrows(UnsupportedOperationException.class, () -> s.traits().put("x", "y"));
        assertThrows(UnsupportedOperationException.class, () -> s.ammo().rounds().put("arrow", 5L));
        assertThrows(UnsupportedOperationException.class, () -> s.targets().categories().put("players", true));
        f.port().applyChange(ref.unitId(), s.revision(), UnitChange.builder().level(3).trait("note", "x").build());
        assertEquals(1, s.level());
        assertFalse(s.traits().containsKey("note"));
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void traitsCanNotTakeTheNameOfACoreValue(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        for (String core : new String[] {"level", "HP", "ammo", "revision", "owner"}) {
            long rev = snap(f, ref).revision();
            ChangeResult r = f.port().applyChange(ref.unitId(), rev, UnitChange.builder().trait(core, "9").build());
            assertEquals(ChangeResult.Status.REJECTED, r.status(), core);
            assertEquals(1, snap(f, ref).level());
            assertFalse(snap(f, ref).traits().containsKey(core));
        }
        long rev = snap(f, ref).revision();
        assertEquals(ChangeResult.Status.REJECTED,
                f.port().applyChange(ref.unitId(), rev, UnitChange.builder().trait("a.b", "x").build()).status(),
                "a dot would split the name in a saved file");
        assertTrue(f.port().applyChange(ref.unitId(), rev, UnitChange.builder().trait("note", "x").build()).applied());
        rev = snap(f, ref).revision();
        assertTrue(f.port().applyChange(ref.unitId(), rev, UnitChange.builder().removeTrait("note").build()).applied());
        assertFalse(snap(f, ref).traits().containsKey("note"));
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void aChangeWithOneBadValueChangesNothingAtAll(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        UnitSnapshot before = snap(f, ref);
        UnitChange[] bad = {
                UnitChange.builder().enabled(false).hp(-1).build(),
                UnitChange.builder().enabled(false).hp(before.maxHp() + 1).build(),
                UnitChange.builder().level(0).build(),
                UnitChange.builder().level(99).build(),
                UnitChange.builder().level(2).wear(-1).build(),
                UnitChange.builder().level(2).targets(new TargetPrefs(Map.of("dragons", true), "closest")).build(),
                UnitChange.builder().level(2).targets(new TargetPrefs(Map.of("players", true), "randomly")).build(),
                UnitChange.builder().level(2).trait("note", "x").removeTrait("note").build(),
        };
        for (UnitChange c : bad) {
            ChangeResult r = f.port().applyChange(ref.unitId(), before.revision(), c);
            assertEquals(ChangeResult.Status.REJECTED, r.status(), c.toString());
            assertNotNull(r.reason());
            assertEquals(before, snap(f, ref), "nothing of " + c + " was applied");
        }
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void aUnitThatCanNotActStillHasItsStateAndARemovedOneIsGone(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        assertTrue(f.port().isOperational(ref.unitId()));
        UnitPosition at = f.port().origin(ref.unitId()).orElseThrow();
        assertEquals(f.world(), at.world());

        f.disable(ref.unitId());
        assertFalse(f.port().isOperational(ref.unitId()));
        assertTrue(f.port().snapshot(ref.unitId()).isPresent());

        long rev = snap(f, ref).revision();
        f.remove(ref.unitId());
        assertTrue(f.port().snapshot(ref.unitId()).isEmpty());
        assertTrue(f.port().origin(ref.unitId()).isEmpty());
        assertFalse(f.port().isOperational(ref.unitId()));
        assertFalse(f.port().units().contains(ref));
        assertEquals(ChangeResult.Status.GONE, f.port().applyChange(ref.unitId(), rev, UnitChange.builder().level(2).build()).status());
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void aUnitAtZeroHealthCanNotAct(Impl impl) {
        Fixture f = fixture(impl);
        UnitRef ref = make(f);
        long rev = snap(f, ref).revision();
        ChangeResult r = f.port().applyChange(ref.unitId(), rev, UnitChange.builder().hp(0).build());
        // the unit stays (a turret is not destroyed by this, as with the admin command) but can no longer act
        assertNotEquals(ChangeResult.Status.REJECTED, r.status(), r.reason());
        assertFalse(f.port().isOperational(ref.unitId()));
    }

    @Test
    void aTurretAndADroneOfTheSameTypeAreNeverMixedUp() {
        TurretFixture turrets = new TurretFixture(dir);
        DroneFixture drones = new DroneFixture();
        UUID owner = UUID.randomUUID();
        UnitRef turret = turrets.create(owner, "healing");
        UnitRef drone = drones.create(owner, "healing");
        assertEquals(turret.typeId(), drone.typeId());
        assertNotEquals(turret.typeKey(), drone.typeKey());
        assertEquals("turret:healing", turret.typeKey());
        assertEquals("drone:healing", drone.typeKey());

        UnitPorts ports = new UnitPorts();
        ports.register(turrets.port());
        ports.register(drones.port());
        assertSame(turrets.port(), ports.holding(turret.unitId()).orElseThrow());
        assertSame(drones.port(), ports.holding(drone.unitId()).orElseThrow());
        assertThrows(IllegalStateException.class, () -> ports.register(new FakeDronePort()));
    }

    @Test
    void aSnapshotRefusesATraitNamedLikeACoreValue() {
        UnitRef ref = new UnitRef(UUID.randomUUID(), UUID.randomUUID(), UnitKind.DRONE, "laser");
        TargetPrefs prefs = new TargetPrefs(Map.of(), "closest");
        assertThrows(IllegalArgumentException.class, () -> new UnitSnapshot(ref, 1, 1, "default", 5, 10, 0, true,
                prefs, AmmoView.EMPTY, Map.of("level", "9")));
        assertThrows(IllegalArgumentException.class, () -> new UnitSnapshot(ref, 1, 1, "default", 11, 10, 0, true,
                prefs, AmmoView.EMPTY, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new AmmoView(Map.of("arrow", -1L)));
        assertThrows(ArithmeticException.class, () -> new AmmoView(Map.of("a", Long.MAX_VALUE, "b", 1L)));
        assertThrows(IllegalArgumentException.class, () -> new UnitSnapshot(ref, 1, 1, "default", 5,
                Double.POSITIVE_INFINITY, 0, true, prefs, AmmoView.EMPTY, Map.of()));
    }

    @Test
    void aTargetGroupCanNotBeNamedTwiceInDifferentCase() {
        Map<String, Boolean> twice = new java.util.HashMap<>();
        twice.put("Players", true);
        twice.put("players", false);
        assertThrows(IllegalArgumentException.class, () -> new TargetPrefs(twice, "closest"));
        assertEquals(Map.of("players", true), new TargetPrefs(Map.of("PLAYERS", true), "Closest").categories());
    }
}
