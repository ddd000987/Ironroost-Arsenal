package tw.sunlittown.ironroost.turret;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.Location;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.core.ChangeResult;
import tw.sunlittown.ironroost.core.TargetPrefs;
import tw.sunlittown.ironroost.core.UnitChange;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.core.UnitPort;
import tw.sunlittown.ironroost.core.UnitPosition;
import tw.sunlittown.ironroost.core.UnitSnapshot;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.TrustedList;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.type.TurretType;

import java.nio.file.Path;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** What only turrets have: how the adapter maps a turret, and that turrets play exactly as before it. */
class TurretAdapterTest {

    @TempDir
    Path dir;
    TestCore t;
    TurretAdapter adapter;
    Mocks.TestPlayer owner;
    Turret turret;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        adapter = new TurretAdapter(t.core);
        owner = Mocks.player(t.platform, "Owner");
        turret = t.place(owner, TestCore.pos(0, 64, 0));
    }

    UnitSnapshot snap() {
        return adapter.snapshot(turret.id()).orElseThrow();
    }

    @Test
    void aSnapshotShowsTheTurretAsItIs() {
        UnitSnapshot s = snap();
        assertEquals(turret.id(), s.ref().unitId());
        assertEquals(owner.id, s.ref().ownerId());
        assertEquals("burst", s.ref().typeId());
        assertEquals(turret.ammo(), s.ammo().total());
        assertEquals(t.core.health().current(turret, t.burst()), s.hp());
        assertEquals(t.core.health().max(turret, t.burst()), s.maxHp());
        assertEquals(turret.settings().enabled(), s.enabled());
        assertTrue(s.targets().targets("monsters"));
        assertEquals(turret.settings().priority().name().toLowerCase(), s.targets().priority());
        assertEquals(TurretAdapter.GROUP, s.group());
    }

    @Test
    void firingStillWorksAndShowsAsANewRevisionWithFewerRounds() {
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20);
        t.platform.entities.add(zombie);
        UnitSnapshot before = snap();
        t.fire();
        assertEquals(1, t.platform.hits.size(), "the turret fires as it did before the adapter");
        UnitSnapshot after = snap();
        assertTrue(after.ammo().total() < before.ammo().total());
        assertTrue(after.revision() > before.revision());
        assertEquals(ChangeResult.Status.STALE,
                adapter.applyChange(turret.id(), before.revision(), UnitChange.builder().enabled(false).build()).status(),
                "a change decided before the shot is refused");
    }

    @Test
    void openingTheMenuChangesNothing() {
        UnitSnapshot before = snap();
        t.core.menus().open(owner.player, turret, Menus.MAIN);
        t.core.menus().open(owner.player, turret, Menus.OPTIONS);
        assertEquals(before, snap());
    }

    @Test
    void theOriginIsTheMuzzleTheTurretLoopShootsFrom() {
        TurretType type = t.burst();
        Location muzzle = t.platform.worlds().muzzle(turret.pos(), type.muzzleHeight());
        UnitPosition o = adapter.origin(turret.id()).orElseThrow();
        assertEquals(turret.pos().world(), o.world());
        assertEquals(muzzle.getX(), o.x());
        assertEquals(muzzle.getY(), o.y());
        assertEquals(muzzle.getZ(), o.z());
    }

    @Test
    void valuesOtherFeaturesKeepAreNotTraitsAndCanNotBeWrittenAsTraits() {
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        TrustedList.add(turret, bob.id, "Bob");
        t.core.ammo().setInfinite(turret, true);
        t.core.rules().setPeacekeeping(turret, true);
        turret.data().put("level", "99");
        turret.data().put("Odd.Key", "from an older version");
        turret.data().put("note", "kept");
        UnitSnapshot s = snap();
        assertEquals(java.util.Map.of("note", "kept"), s.traits());
        assertEquals(1, s.level(), "a saved value named like a core value never replaces it");
        for (String owned : TurretAdapter.OWNED_KEYS) {
            ChangeResult r = adapter.applyChange(turret.id(), s.revision(), UnitChange.builder().trait(owned, "x").build());
            assertEquals(ChangeResult.Status.REJECTED, r.status(), owned);
            r = adapter.applyChange(turret.id(), s.revision(), UnitChange.builder().removeTrait(owned).build());
            assertEquals(ChangeResult.Status.REJECTED, r.status(), owned);
        }
        assertTrue(TrustedList.contains(turret, bob.id), "the trusted list is untouched");
    }

    @Test
    void healthIsSetLikeTheAdminCommandAndFollowsANewLevel() {
        TurretType type = t.burst();
        double max1 = t.core.health().maxAt(type, 1);
        double maxTop = t.core.health().maxAt(type, type.maxLevel());
        assertTrue(maxTop > max1, "burst gains health with levels");
        ChangeResult r = adapter.applyChange(turret.id(), snap().revision(), UnitChange.builder().hp(max1 / 2).build());
        assertTrue(r.applied(), r.reason());
        assertEquals(max1 / 2, t.core.health().current(turret, type), 0.01);

        assertEquals(ChangeResult.Status.REJECTED,
                adapter.applyChange(turret.id(), snap().revision(), UnitChange.builder().hp(maxTop).build()).status());
        r = adapter.applyChange(turret.id(), snap().revision(),
                UnitChange.builder().level(type.maxLevel()).hp(maxTop).build());
        assertTrue(r.applied(), r.reason());
        assertEquals(maxTop, r.snapshot().hp(), 0.01);
        assertEquals(type.maxLevel(), turret.level());
    }

    @Test
    void aTurretAtZeroHealthStaysButCanNotAct() {
        ChangeResult r = adapter.applyChange(turret.id(), snap().revision(), UnitChange.builder().hp(0).build());
        assertTrue(r.applied(), r.reason());
        assertNotNull(t.core.turrets().byId(turret.id()), "not destroyed, as with the admin command");
        assertFalse(adapter.isOperational(turret.id()));
        t.core.health().set(turret, 5);
        assertTrue(adapter.isOperational(turret.id()));
    }

    @Test
    void withHealthOffTheHealthCanNotBeSet() {
        t.edit("config.yml", "health:\n  # Switches health as a whole. When off, turrets can't be destroyed"
                + " (explosions follow protection.explosion-proof above)\n  enabled: true",
                "health:\n  enabled: false");
        assertFalse(t.core.health().enabled(t.burst()));
        ChangeResult r = adapter.applyChange(turret.id(), snap().revision(), UnitChange.builder().hp(1).build());
        assertEquals(ChangeResult.Status.REJECTED, r.status());
        assertTrue(adapter.isOperational(turret.id()));
    }

    @Test
    void wearIsSavedWithTheTurret() {
        assertTrue(adapter.applyChange(turret.id(), snap().revision(), UnitChange.builder().wear(7).trait("note", "x").build()).applied());
        assertTrue(t.core.turrets().isDirty(), "a change through the adapter gets saved");
        t.core.stop();

        TestCore again = new TestCore(dir);
        TurretAdapter second = new TurretAdapter(again.core);
        UnitSnapshot back = second.snapshot(turret.id()).orElseThrow();
        assertEquals(7, back.wear());
        assertEquals("x", back.traits().get("note"));

        assertTrue(second.applyChange(turret.id(), back.revision(), UnitChange.builder().wear(0).build()).applied());
        assertFalse(again.core.turrets().byId(turret.id()).data().containsKey(TurretAdapter.WEAR_KEY),
                "no wear leaves nothing in the saved file");
    }

    @Test
    void aChangeThatChangesNothingDoesNotAskForASave() {
        t.core.turrets().clearDirty();
        assertTrue(adapter.applyChange(turret.id(), snap().revision(), UnitChange.builder().level(1).build()).applied());
        assertFalse(t.core.turrets().isDirty());
    }

    @Test
    void removedTurretsAreForgotten() {
        snap();
        assertEquals(1, adapter.remembered());
        assertTrue(t.core.service().pickUp(owner.player, turret));
        assertEquals(0, adapter.remembered());
        assertTrue(adapter.snapshot(turret.id()).isEmpty());
    }

    @Test
    void aRemovedTurretStillHeldBySomeoneIsReadButNotRemembered() {
        assertTrue(t.core.service().pickUp(owner.player, turret));
        UnitSnapshot late = adapter.snapshot(turret);
        assertEquals(turret.id(), late.ref().unitId());
        assertEquals(0, adapter.remembered(), "a removed turret must not linger in the adapter");
    }

    @Test
    void onlyPrioritiesTheTypeAllowsCanBeChosen() {
        // healing turrets only pick the weakest target (allowed-priorities: LOWEST_HEALTH), as in the options menu
        Turret healer = t.placeType(owner, "healing", TestCore.pos(20, 64, 0));
        UnitSnapshot s = adapter.snapshot(healer.id()).orElseThrow();
        ChangeResult r = adapter.applyChange(healer.id(), s.revision(),
                UnitChange.builder().targets(new TargetPrefs(Map.of("players", true), "closest")).build());
        assertEquals(ChangeResult.Status.REJECTED, r.status());
        assertEquals(s, adapter.snapshot(healer.id()).orElseThrow(), "nothing of the refused change was applied");
        r = adapter.applyChange(healer.id(), s.revision(),
                UnitChange.builder().targets(new TargetPrefs(Map.of("players", true), "lowest_health")).build());
        assertTrue(r.applied(), r.reason());

        // a priority left over from an older type file can be kept while other groups change
        healer.settings().setPriority(Priority.FARTHEST);
        s = adapter.snapshot(healer.id()).orElseThrow();
        r = adapter.applyChange(healer.id(), s.revision(),
                UnitChange.builder().targets(new TargetPrefs(Map.of("animals", true), "farthest")).build());
        assertTrue(r.applied(), r.reason());
        assertTrue(r.snapshot().targets().targets("animals"));
    }

    @Test
    void aTurretWhoseChunkIsNotLoadedCanNotAct() {
        t.platform.unloadedChunks.add(turret.pos().world() + ":" + turret.pos().chunkX() + ":" + turret.pos().chunkZ());
        assertFalse(adapter.isOperational(turret.id()));
        assertTrue(adapter.snapshot(turret.id()).isPresent());
    }

    @Test
    void thePluginCoreOffersTurretsThroughTheUnitPorts(@TempDir Path other) {
        FakePlatform platform = new FakePlatform(other);
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        UnitPort port = core.units().port(UnitKind.TURRET).orElseThrow();
        assertTrue(core.units().port(UnitKind.DRONE).isPresent(), "drones joined in M09");
        Mocks.TestPlayer p = Mocks.player(platform, "Bob");
        platform.putBlock(TestCore.pos(3, 64, 3), core.turrets().types().get("burst").block());
        Turret placed = core.turrets().service().place(p.player, core.turrets().types().get("burst"), TestCore.pos(3, 64, 3));
        assertEquals(1, port.units().size());
        assertSame(port, core.units().holding(placed.id()).orElseThrow());
        core.stop();
    }
}
