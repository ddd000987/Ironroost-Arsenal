package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.Facing;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** A turret holds its fire until its gun points at the target. */
class AimBeforeFiringTest {

    /** animations.turn-ticks in the bundled config.yml. */
    private static final int TURN = 4;

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;

    @BeforeEach
    void setUp() throws java.io.IOException {
        t = new TestCore(java.nio.file.Files.createTempDirectory(dir, "server"));
        t.edit("config.yml", "sweep-degrees: 90", "sweep-degrees: 0"); // idle, it looks the way it was placed
        t.gunsTurnFirst();
        owner = Mocks.player(t.platform, "Owner");
    }

    private Turret turret(String type) {
        Turret turret = t.placeType(owner, type, TestCore.pos(0, 64, 0));
        turret.data().put(Facing.KEY, "0"); // south
        t.core.heads().upkeep();
        return turret;
    }

    private Zombie zombie(double x, double z) {
        Zombie e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, 64, z, 2000);
        t.platform.entities.add(e);
        return e;
    }

    private static void stand(LivingEntity e, double x, double z) {
        when(e.getLocation()).thenAnswer(i -> new Location(Mocks.WORLD, x, 64, z));
    }

    /** One server tick, in the order of the real one. */
    private void tick() {
        t.core.heads().tick();
        t.core.ticker().run();
    }

    /** Ticks until the next hit, that one included. */
    private int ticksToAHit() {
        int before = t.platform.hits.size();
        for (int i = 1; i <= 60; i++) {
            tick();
            if (t.platform.hits.size() > before) {
                return i;
            }
        }
        return fail("it never fires");
    }

    @Test
    void itTurnsFirstAndPaysNothingMeanwhile() {
        Turret turret = turret("burst");
        long ammo = t.core.ammo().usable(turret, t.burst());
        zombie(0.5, -5); // behind it
        for (int i = 0; i < TURN; i++) {
            tick();
            assertEquals(180, Math.abs(t.platform.visuals.aims.get(turret.id())[0]), 0.5, "it turns at once");
            assertTrue(t.platform.hits.isEmpty(), "tick " + i);
            assertFalse(t.platform.effects.contains("shoot burst"));
        }
        assertEquals(ammo, t.core.ammo().usable(turret, t.burst()));
        tick();
        assertEquals(1, t.platform.hits.size());
        assertTrue(t.core.ammo().usable(turret, t.burst()) < ammo);
        assertEquals(20, ticksToAHit(), "from then on only its cooldown counts");
    }

    @Test
    void aTargetInFrontOfItIsShotAtOnce() {
        turret("burst");
        zombie(1, 8);
        assertEquals(1, ticksToAHit());
    }

    @Test
    void theNextTargetIsTurnedToAsWell() {
        turret("burst");
        Zombie first = zombie(0.5, 8);
        assertEquals(1, ticksToAHit());
        t.platform.entities.remove(first);
        when(first.isDead()).thenReturn(true);
        when(first.isValid()).thenReturn(false);
        zombie(8, 0.5);
        int waited = ticksToAHit();
        assertTrue(waited >= 20 + TURN && waited <= 20 + TURN + 10, "waited " + waited);
    }

    @Test
    void aFastTargetRunningAroundItIsStillShot() throws java.io.IOException {
        for (String type : new String[]{"burst", "machine_gun"}) {
            setUp();
            turret(type);
            Zombie z = zombie(0.5, 4.5);
            for (int i = 1; i <= 200; i++) {
                double a = Math.toRadians(6 * i); // a full circle in three seconds
                stand(z, 0.5 + 4 * Math.sin(a), 0.5 + 4 * Math.cos(a));
                tick();
            }
            int most = 200 / t.core.types().get(type).stats(1).cooldownTicks();
            assertTrue(t.platform.hits.size() >= most * 0.8, type + ": " + t.platform.hits.size() + " of " + most);
        }
    }

    @Test
    void betweenTwoTargetsItShootsMoreThanItTurns() {
        turret("machine_gun");
        Zombie a = zombie(0.5, 6), b = zombie(0.5, -5);
        for (int i = 0; i < 200; i++) { // now one, now the other is nearer
            stand(a, 0.5, i / 5 % 2 == 0 ? 6 : 8);
            stand(b, 0.5, i / 5 % 2 == 0 ? -7 : -5);
            tick();
        }
        int most = 200 / t.core.types().get("machine_gun").stats(1).cooldownTicks();
        assertTrue(t.platform.hits.size() >= most * 0.6, t.platform.hits.size() + " of " + most);
        assertTrue(t.platform.hits.stream().anyMatch(h -> h.target() == a));
        assertTrue(t.platform.hits.stream().anyMatch(h -> h.target() == b));
    }

    @Test
    void theMachineGunTurnsWhileItsBarrelsStillSpin() {
        turret("machine_gun");
        Zombie z = zombie(0.5, 8);
        for (int i = 0; i < 20; i++) {
            tick();
        }
        stand(z, 0.5, -8);
        int hits = t.platform.hits.size(), waited = ticksToAHit();
        assertTrue(waited >= 3 && waited <= 8, "waited " + waited + " after " + hits);
    }

    @Test
    void withoutTheAnimationNothingWaits() {
        t.edit("config.yml", "  enabled: true\n  # Ticks to turn", "  enabled: false\n  # Ticks to turn");
        t.gunsTurnFirst();
        turret("burst");
        zombie(0.5, -5);
        assertEquals(1, ticksToAHit());
    }
}
