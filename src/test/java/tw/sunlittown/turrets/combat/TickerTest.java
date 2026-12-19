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
        int interval = t.core.settings().scanIntervalTicks();
        for (int i = 0; i < ticks; i += interval) {
            t.core.ticker().run();
        }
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
    }

    @Test
    void reloadRestartsTheLoopWithoutDuplicates() {
        t.core.reload();
        t.core.reload();
        assertEquals(4, t.platform.repeating.size());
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
        Files.writeString(other.resolve("types/burst.yml"),
                Files.readString(other.resolve("types/burst.yml")).replace("accuracy: 1.0", "accuracy: 0.5")
                        .replace("max-targets: 1", "max-targets: 1"));
        t2.core.reload();
        Mocks.TestPlayer o = Mocks.player(t2.platform, "O");
        t2.place(o, TestCore.pos(0, 64, 0));
        LivingEntity z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20);
        t2.platform.entities.add(z);
        for (int i = 0; i < 400; i++) {
            t2.core.ticker().run();
        }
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

}
