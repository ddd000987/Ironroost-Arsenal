package tw.sunlittown.turrets.review;


import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.Categorizer;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.ironroost.hooks.RetryGate;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** The fixes the server owner picked after the second review (version 1.2.0). */
class ChosenFixesTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Mocks.TestPlayer alice;
    Turret turret;
    Zombie zombie;

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        alice = Mocks.player(t.platform, "Alice").at(5, 64, 0);
        turret = t.place(owner, TestCore.pos(0, 64, 0));
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        t.platform.entities.add(alice.player);
        zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64, 5, 20);
        t.platform.entities.add(zombie);
    }

    void config(String from, String to) throws Exception {
        String s = Files.readString(dir.resolve("config.yml"));
        assertTrue(s.contains(from), "config.yml has " + from);
        Files.writeString(dir.resolve("config.yml"), s.replace(from, to));
        List<String> problems = t.core.reload();
        assertTrue(problems.isEmpty(), problems.toString());
    }

    /** Every entity the turret would be willing to shoot. */
    List<LivingEntity> targets() {
        var stats = t.burst().stats(turret.level());
        var muzzle = t.platform.muzzle(turret.pos(), t.burst().muzzleHeight());
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : t.platform.nearby(muzzle, stats.range())) {
            var ctx = new TargetContext(new tw.sunlittown.turrets.combat.TurretShooter(turret, t.burst(), stats), e, Categorizer.of(e, t.burst().targeting()),
                    TargetSelector.aimPoint(e).distanceSquared(muzzle), muzzle);
            if (t.core.filters().cheapRejection(ctx) == null && t.core.filters().expensiveRejection(ctx) == null) {
                out.add(e);
            }
        }
        return out;
    }

    String deny(Mocks.TestPlayer p, BlockPos pos) {
        var d = t.core.service().checkPlace(p.player, t.burst(), pos);
        return d == null ? null : d.langKey();
    }

    // ------------------------------------------------------------------ Towny failing: play safe, try again

    @Test
    void whileTownyFailsNoTurretIsPlacedUnderTheTownRules() throws Exception {
        t.platform.townyInstalled = true;
        BlockPos home = TestCore.pos(100, 64, 100);
        t.platform.towns.townAt.put(home, "sun");
        t.platform.towns.townOf.put(alice.id, "sun");
        assertNull(deny(alice, home));

        t.platform.towns.failing = true;
        assertEquals("place.towny-unavailable", deny(alice, home), "can't check: don't allow");
        assertFalse(t.msg("place.towny-unavailable").isBlank());

        t.platform.towns.failing = false; // works again after the wait
        assertNull(deny(alice, home));

        config("placement: OWN_TOWN", "placement: ANYWHERE");
        t.platform.towns.failing = true;
        assertNull(deny(alice, TestCore.pos(300, 64, 300)), "no town rule to check, so nothing to wait for");
    }

    @Test
    void whileTownyFailsTurretsLeavePlayersAlone() {
        t.platform.townyInstalled = true;
        assertTrue(targets().contains(alice.player));
        t.platform.towns.failing = true;
        assertFalse(targets().contains(alice.player), "Towny can't say who is a friend");
        assertTrue(targets().contains(zombie), "mobs are still shot");
        t.platform.towns.failing = false;
        assertTrue(targets().contains(alice.player));
    }

    @Test
    void theRetryGateWaitsAndThenTriesAgain() {
        AtomicLong now = new AtomicLong(1_000);
        RetryGate gate = new RetryGate(now::get, 60_000);
        assertFalse(gate.closed());
        assertTrue(gate.failed(), "a new failure is logged");
        assertTrue(gate.closed());
        now.addAndGet(59_999);
        assertTrue(gate.closed(), "still waiting");
        now.addAndGet(1);
        assertFalse(gate.closed(), "tries again after a minute");
        assertFalse(gate.failed(), "failing again isn't logged twice");
        assertTrue(gate.closed());
        now.addAndGet(60_000);
        assertTrue(gate.succeeded(), "working again is logged once");
        assertFalse(gate.succeeded());
    }

    // ------------------------------------------------------------------ special items aren't ammo

    @Test
    void plainAmmoDoesNotTakeSpecialItems() {
        Turret fresh = t.placeNew(owner, TestCore.pos(20, 64, 20));
        t.platform.putSpecialItem(owner.player, 0, "ARROW", 10); // renamed or another plugin's arrows
        t.platform.putItem(owner.player, 1, "ARROW", null, 5);
        long before = fresh.ammo();
        assertEquals(5, t.core.ammo().depositAll(owner.player, fresh));
        assertEquals(before + 5, fresh.ammo());
        assertEquals(10, t.platform.slot(owner.player, 0).amount(), "the special arrows stay");
    }

    // ------------------------------------------------------------------ no-PvP areas

    @Test
    void inAWorldWithoutPvpOnlyMobsAreShot() throws Exception {
        assertTrue(targets().contains(alice.player));
        t.platform.noPvpWorlds.add("world");
        assertFalse(targets().contains(alice.player));
        assertTrue(targets().contains(zombie));
        config("no-pvp-areas:\n  # Where players can't fight each other, turrets never target players (splash damage spares them too).\n"
                        + "  # Checked at the turret, where a shell lands and where the player stands. Mobs are shot as usual\n  enabled: true",
                "no-pvp-areas:\n  enabled: false");
        assertTrue(targets().contains(alice.player), "switched off: as before");
    }

    @Test
    void aTownWithPvpOffWhereThePlayerStandsSparesThem() throws Exception {
        t.platform.townyInstalled = true;
        t.platform.towns.pvpOff.add(TestCore.pos(5, 64, 0));
        assertFalse(targets().contains(alice.player));
        assertTrue(targets().contains(zombie));
        config("  # towns with PvP off (needs Towny)\n  towny: true", "  # towns with PvP off (needs Towny)\n  towny: false");
        assertTrue(targets().contains(alice.player));
    }

    @Test
    void aWorldGuardRegionWithPvpDeniedAtTheTurretSparesPlayers() throws Exception {
        t.platform.regions.installed = true;
        t.platform.regions.denyPvp(0, 0);
        assertFalse(targets().contains(alice.player));
        assertTrue(targets().contains(zombie));
        t.platform.regions.pvpOffColumns.clear();
        assertTrue(targets().contains(alice.player));
        t.platform.regions.failing = true;
        assertFalse(targets().contains(alice.player), "WorldGuard failing: play safe");
    }
}
