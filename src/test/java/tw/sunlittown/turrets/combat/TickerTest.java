package tw.sunlittown.turrets.combat;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TickerTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Turret turret;
    Zombie zombie;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        turret = t.place(owner, TestCore.pos(0, 64, 0));
        zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20);
        t.platform.entities.add(zombie);
    }

    /** Runs the turret loop for the given number of server ticks. */
    void runTicks(int ticks) {
        t.core.ticker().runTicks(ticks);
    }

    @Test
    void shootsAndWaitsForTheCooldown() {
        t.core.ticker().run();
        assertEquals(1, t.platform.hits.size());
        assertEquals(zombie, t.platform.hits.getFirst().target());
        assertEquals(4.0, t.platform.hits.getFirst().amount());
        assertTrue(t.platform.effects.contains("shoot burst"));
        assertTrue(t.platform.effects.contains("hit burst"));
        // cooldown is 20 ticks; the loop runs every 5
        runTicks(15);
        assertEquals(1, t.platform.hits.size());
        runTicks(5);
        assertEquals(2, t.platform.hits.size());
        runTicks(200);
        assertEquals(12, t.platform.hits.size(), "one shot per second");
    }

    @Test
    void switchedOffTurretDoesNothing() {
        turret.settings().setEnabled(false);
        runTicks(100);
        assertEquals(0, t.platform.hits.size());
    }

    @Test
    void unloadedChunkIsLeftAlone() {
        t.platform.unloadedChunks.add("world:0:0");
        t.platform.blocks.clear();
        runTicks(100);
        assertEquals(0, t.platform.hits.size());
        assertNotNull(t.core.turrets().byId(turret.id()), "not removed while its chunk is unloaded");
    }

    @Test
    void missingBlockRemovesTheTurret() {
        t.platform.blocks.clear();
        t.core.ticker().run();
        assertNull(t.core.turrets().byId(turret.id()));
        assertEquals(0, t.platform.hits.size());
    }

    @Test
    void missingBlockCanBeKept() throws Exception {
        Files.writeString(dir.resolve("config.yml"),
                Files.readString(dir.resolve("config.yml")).replace("remove-when-block-missing: true", "remove-when-block-missing: false"));
        t.core.reload();
        t.platform.blocks.clear();
        t.core.ticker().run();
        assertNotNull(t.core.turrets().byId(turret.id()));
        assertEquals(0, t.platform.hits.size());
        t.platform.blockChecks = 0;
        runTicks(100);
        assertEquals(0, t.platform.hits.size());
        assertTrue(t.platform.blockChecks <= 10, "looked at now and then, not on every tick: " + t.platform.blockChecks);
    }

    @Test
    void reloadRestartsTheLoopWithoutDuplicates() {
        t.core.reload();
        t.core.reload();
        assertEquals(8, t.platform.repeating.size(), "seven turret loops and the storage tick, none twice");
        t.platform.runRepeating();
        assertEquals(1, t.platform.hits.size());
    }

    @Test
    void hooksCanBlockChangeAndWatchShots() {
        List<String> seen = new ArrayList<>();
        t.core.hooks().gates.add(new CombatHooks.FireGate() {
            public String id() { return "pause"; }
            public boolean canFire(Turret tur, tw.sunlittown.turrets.type.TurretType type) {
                return !tur.data().containsKey("paused");
            }
        });
        t.core.hooks().damageModifiers.add(new CombatHooks.DamageModifier() {
            public String id() { return "double"; }
            public double modify(FireContext ctx, LivingEntity target, double dmg) { return dmg * 2; }
        });
        t.core.hooks().hitListeners.add(new CombatHooks.HitListener() {
            public String id() { return "watch"; }
            public void onHit(FireContext ctx, LivingEntity target, double dmg) { seen.add("hit " + dmg); }
        });
        t.core.hooks().afterFire.add(new CombatHooks.AfterFire() {
            public String id() { return "after"; }
            public void afterFire(FireContext ctx, int shots, int hits) { seen.add(shots + "/" + hits); }
        });
        turret.data().put("paused", "1");
        runTicks(40);
        assertEquals(0, t.platform.hits.size());
        turret.data().remove("paused");
        t.core.ticker().run();
        assertEquals(8.0, t.platform.hits.getFirst().amount());
        assertEquals(List.of("hit 8.0", "1/1"), seen);
    }

    @Test
    void damageIsMarkedAsTurretDamageWhileDealt() {
        List<Turret> during = new ArrayList<>();
        t.platform.onDamage = () -> during.add(TurretDamage.current());
        t.core.ticker().run();
        assertEquals(List.of(turret), during);
        assertNull(TurretDamage.current());
    }

    @Test
    void accuracyMakesSomeShotsMiss(@TempDir Path other) throws Exception {
        TestCore t2 = new TestCore(other, new java.util.SplittableRandom(42));
        Files.writeString(other.resolve("weapons/burst.yml"),
                Files.readString(other.resolve("weapons/burst.yml")).replace("accuracy: 1.0", "accuracy: 0.5"));
        t2.core.reload();
        Mocks.TestPlayer o = Mocks.player(t2.platform, "O");
        t2.place(o, TestCore.pos(0, 64, 0));
        LivingEntity z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20);
        t2.platform.entities.add(z);
        t2.core.ticker().runTicks(2000);
        long shots = t2.platform.effects.stream().filter(e -> e.startsWith("shoot")).count();
        assertEquals(100, shots);
        assertTrue(t2.platform.hits.size() > 30 && t2.platform.hits.size() < 70, "about half hit: " + t2.platform.hits.size());
        assertEquals(100, t2.platform.effects.stream().filter(e -> e.startsWith("hit") || e.startsWith("miss")).count());
    }

    @Test
    void oneBrokenTurretDoesNotStopTheOthers() {
        Turret second = t.place(owner, TestCore.pos(30, 64, 0));
        Zombie other = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 33, 64, 0, 20);
        t.platform.entities.add(other);
        org.mockito.Mockito.when(zombie.getHealth()).thenThrow(new IllegalStateException("boom"));
        org.mockito.Mockito.when(zombie.isValid()).thenThrow(new IllegalStateException("boom"));
        t.core.ticker().run();
        assertTrue(t.platform.hits.stream().anyMatch(h -> h.target() == other));
        assertFalse(t.platform.warnings.isEmpty());
        assertNotNull(second);
    }


    @Test
    void aWeaponThatThrowsWaitsItsCooldownInsteadOfTryingEveryTick() {
        boolean[] broken = {true};
        t.core.hooks().hitListeners.add(new CombatHooks.HitListener() {
            public String id() { return "broken"; }
            public void onHit(FireContext ctx, LivingEntity target, double damage) {
                if (broken[0]) {
                    throw new IllegalStateException("broken effect");
                }
            }
        });
        runTicks(20); // the burst turret's cooldown is 20 ticks
        assertEquals(1, t.platform.hits.size(), "the shot that threw was dealt (and paid for) once");
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("broken effect")).count(),
                "one warning per cooldown, not one per tick: " + t.platform.warnings);
        broken[0] = false;
        runTicks(1);
        assertEquals(2, t.platform.hits.size(), "works again at the next cooldown");
    }


    // ------------------------------------------------------------------ M06: one clock, separate scan and shot timers

    long hitsOn(Object target) {
        return t.platform.hits.stream().filter(h -> h.target() == target).count();
    }

    @Test
    void aFastWeaponFiresOnTimeWhateverTheScanInterval() {
        // T05: a 2-tick weapon with 3-tick searches, next to a 20-tick turret elsewhere: ten shots in twenty ticks
        t.edit("config.yml", "scan-interval-ticks: 5", "scan-interval-ticks: 3");
        t.edit("weapons/burst.yml", "cooldown-ticks: 20", "cooldown-ticks: 2");
        Turret slow = t.placeType(owner, "siege", TestCore.pos(100, 64, 0));
        Zombie far = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 106, 64, 0, 20);
        t.platform.entities.add(far);
        t.core.ticker().readyAll();
        t.core.ticker().runTicks(20);
        assertEquals(10, hitsOn(zombie), "every second tick from the first");
        t.core.ticker().run(); // the 21st tick: due again
        assertEquals(11, hitsOn(zombie));
        assertNotNull(slow);

        t.core.reload();
        long before = hitsOn(zombie);
        t.core.ticker().run();
        assertEquals(before, hitsOn(zombie), "a reload gives no extra shot: the cooldown carries on");
        t.core.ticker().run();
        assertEquals(before + 1, hitsOn(zombie));

        // the server stalls (the clock jumps 100 ticks): one shot, not the fifty missed
        t.core.clock().advance(100);
        before = hitsOn(zombie);
        t.core.ticker().run();
        assertEquals(before + 1, hitsOn(zombie), "no catching up after a lag");
    }

    @Test
    void aTurretWithNoHealthLeftDoesNotFire() {
        t.core.health().set(turret, 0);
        assertNotNull(t.core.turrets().byId(turret.id()), "set to 0 by an admin, not destroyed");
        runTicks(60);
        assertEquals(0, t.platform.hits.size());
        t.core.health().set(turret, 10);
        runTicks(10);
        assertEquals(1, t.platform.hits.size(), "fires again once it has health");
    }

    @Test
    void idleTurretsLookLessOftenButStillReactQuickly() {
        t.platform.entities.remove(zombie);
        t.platform.nearbyCalls = 0;
        runTicks(100);
        int looks = t.platform.nearbyCalls;
        assertTrue(looks >= 8 && looks <= 14, "every 5 ticks at first, then every 10: " + looks);
        t.platform.entities.add(zombie);
        runTicks(10);
        assertEquals(1, t.platform.hits.size(), "a new arrival is shot within the idle interval");
    }

    @Test
    void turretsLoadedAtStartSpreadTheirFirstSearch(@TempDir Path other) {
        TestCore first = new TestCore(other);
        Mocks.TestPlayer o = Mocks.player(first.platform, "O");
        for (int i = 0; i < 8; i++) {
            first.place(o, TestCore.pos(i * 10, 64, 0));
        }
        first.core.stop();
        TestCore again = new TestCore(other);
        java.util.Set<Long> firstScans = new java.util.HashSet<>();
        long now = again.core.clock().now();
        for (Turret x : again.core.turrets().all()) {
            long at = again.core.runtimes().find(x.id()).nextScan();
            assertTrue(at >= now && at < now + 5, "within one scan interval: " + at);
            firstScans.add(at);
        }
        assertEquals(8, again.core.turrets().size());
        assertTrue(firstScans.size() > 1, "not all in the same tick");
    }

    @Test
    void aRemovedTurretForgetsItsTimersAndLock() {
        t.core.ticker().run();
        assertNotNull(t.core.runtimes().find(turret.id()));
        t.core.service().forget(turret);
        assertNull(t.core.runtimes().find(turret.id()));
    }
}
