package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.testkit.FakeGunPort;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** G05: how much of an explosion reaches each entity (plan 5.3: behind a wall takes less), with WeaponMechanics' math. */
class ExposureTest {

    final FakeGunPort port = new FakeGunPort();
    final ExplosionWorld in = port.explosionWorld();
    final Vector o = new Vector(0.5, 64.2, 0.5);
    final ExplosionShape sphere = new ExplosionShape.Sphere(6);
    final LivingEntity zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3.5, 64, 0.5, 20);

    double exposure(Exposure e) {
        Map<LivingEntity, Double> m = e.map(Mocks.WORLD, o, sphere, List.of(zombie), in);
        return m.getOrDefault(zombie, 0.0);
    }

    /** A solid wall of stone at x = 2 from y 60 to 70, z -3 to 3. */
    void wall() {
        for (int y = 60; y < 70; y++) {
            for (int z = -3; z <= 3; z++) {
                port.stone(2, y, z);
            }
        }
    }

    @Test
    void namesAreReadLikeWeaponMechanics() {
        assertEquals(Exposure.DEFAULT, Exposure.parse("default"));
        assertEquals(Exposure.OPTIMIZED, Exposure.parse("OPTIMIZED"));
        assertEquals(Exposure.DISTANCE, Exposure.parse("distance"));
        assertEquals(Exposure.NONE, Exposure.parse("void"), "WeaponMechanics calls it VOID");
        assertEquals(Exposure.NONE, Exposure.parse("none"));
        assertNull(Exposure.parse("bogus"));
    }

    @Test
    void inTheOpenItIsTheDistanceRate() {
        double d = new Vector(3.5, 64, 0.5).distance(o);
        assertEquals(1.0, exposure(Exposure.NONE));
        assertEquals((6 - d) / 6, exposure(Exposure.DISTANCE), 1e-9, "(r - d) / r");
        assertEquals((12 - d) / 12, exposure(Exposure.DEFAULT), 1e-9, "(2r - d) / 2r, every ray gets through");
        assertEquals((12 - d) / 12, exposure(Exposure.OPTIMIZED), 1e-9);
    }

    @Test
    void behindASolidWallNothingGetsThroughExceptForDistanceAndNone() {
        wall();
        assertEquals(0.0, exposure(Exposure.DEFAULT), "every ray is stopped");
        assertEquals(0.0, exposure(Exposure.OPTIMIZED));
        assertTrue(exposure(Exposure.DISTANCE) > 0, "walls don't help against distance exposure (a rocket)");
        assertEquals(1.0, exposure(Exposure.NONE));
    }

    @Test
    void halfCoverLetsSomeThrough() {
        for (int z = -3; z <= 3; z++) {
            port.stone(2, 64, z); // knee-high wall: the zombie's head is still in the open
        }
        Vector high = new Vector(0.5, 65.2, 0.5); // a blast at chest height: the legs are covered, the head isn't
        double full = (12 - new Vector(3.5, 64, 0.5).distance(high)) / 12;
        double def = Exposure.DEFAULT.map(Mocks.WORLD, high, sphere, List.of(zombie), in).getOrDefault(zombie, 0.0);
        assertTrue(def > 0 && def < full, def + " of " + full);
        double opt = Exposure.OPTIMIZED.map(Mocks.WORLD, high, sphere, List.of(zombie), in).getOrDefault(zombie, 0.0);
        assertTrue(opt > 0 && opt < full, opt + " of " + full);
    }

    @Test
    void theOptimizedWayCountsTheMiddleAsFourRays() {
        org.bukkit.util.BoundingBox box = port.box(zombie);
        assertEquals(1.0, Exposure.corners(Mocks.WORLD, o, box, in));
        // block only the middle ray: 8 corners of 8 get through, the middle adds nothing → 8 / 8
        port.walls.add(new org.bukkit.util.BoundingBox(2.4, 64.6, 0.45, 2.6, 64.7, 0.55));
        assertEquals(8.0 / 8.0, Exposure.corners(Mocks.WORLD, o, box, in), 1e-9);
    }

    @Test
    void anEntityOutsideTwiceTheReachIsLeftOut() {
        LivingEntity far = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 20, 64, 0.5, 20);
        assertTrue(Exposure.DEFAULT.map(Mocks.WORLD, o, sphere, List.of(far), in).isEmpty());
        assertTrue(Exposure.DISTANCE.map(Mocks.WORLD, o, sphere, List.of(far), in).isEmpty(), "negative: left out");
    }
}
