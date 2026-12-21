package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.testkit.FakeGunPort;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G05: the explosion shapes (plan 5.3), with WeaponMechanics' numbers: which blocks each covers, the edge noise, and
 * which entities it reaches.
 */
class ExplosionShapeTest {

    /** Never below any chance: no edge noise. */
    static final RandomGenerator NO_NOISE = () -> Long.MAX_VALUE;
    /** Always below every chance: all edge noise. */
    static final RandomGenerator ALL_NOISE = () -> 0L;

    final FakeGunPort port = new FakeGunPort();
    final ExplosionWorld in = port.explosionWorld();
    final Vector o = new Vector(0.5, 64.5, 0.5);

    @Test
    void aSphereCoversTheBlocksWhoseCornerIsWithinItsRadius() {
        ExplosionShape s = new ExplosionShape.Sphere(3);
        List<BlockSpot> blocks = s.blocks(Mocks.WORLD, o, in, NO_NOISE);
        assertFalse(blocks.isEmpty());
        for (BlockSpot b : blocks) {
            assertTrue(b.distanceSquared(o.getX(), o.getY(), o.getZ()) <= 9, b.toString());
        }
        assertTrue(blocks.contains(new BlockSpot(0, 64, 0)), "the block it is in");
        assertTrue(blocks.contains(new BlockSpot(2, 64, 0)));
        assertFalse(blocks.contains(new BlockSpot(4, 64, 0)), "beyond the radius");
        assertEquals(blocks.size(), new HashSet<>(blocks).size(), "each block once");
        List<BlockSpot> noisy = s.blocks(Mocks.WORLD, o, in, ALL_NOISE);
        assertTrue(noisy.size() < blocks.size(), "blocks near the edge can be left out");
        assertTrue(noisy.contains(new BlockSpot(0, 64, 0)), "the middle never is");
        assertTrue(s.contains(o, new Vector(2.5, 64.5, 0.5)));
        assertFalse(s.contains(o, new Vector(3.6, 64.5, 0.5)));
        assertEquals(3, s.maxDistance());
    }

    @Test
    void aCubeCoversItsWidthAndHeight() {
        ExplosionShape s = new ExplosionShape.Cube(4, 2);
        List<BlockSpot> blocks = s.blocks(Mocks.WORLD, o, in, NO_NOISE);
        assertEquals(4 * 2 * 4, blocks.size(), "WeaponMechanics' loop: -w..w-1 by -h..h-1 by -w..w-1");
        assertTrue(blocks.contains(new BlockSpot(-2, 63, -2)));
        assertTrue(blocks.contains(new BlockSpot(1, 64, 1)));
        assertFalse(blocks.contains(new BlockSpot(0, 65, 0)));
        assertTrue(s.contains(o, new Vector(2.4, 65.4, 0.5)));
        assertFalse(s.contains(o, new Vector(0.5, 66, 0.5)));
        assertEquals(Math.sqrt(4 + 1), s.maxDistance(), 1e-9);
    }

    @Test
    void aParabolaIsABowlUnderTheOrigin() {
        ExplosionShape.Parabola s = new ExplosionShape.Parabola(5, 0.15);
        assertEquals(5, s.depth(), "a depth written positive or negative means the same, as in WeaponMechanics");
        assertEquals(5, new ExplosionShape.Parabola(-5, 0.15).depth());
        assertTrue(s.contains(o, new Vector(0.5, 60, 0.5)), "deep under the middle");
        assertTrue(s.contains(o, new Vector(0.5, 68, 0.5)), "and above it, the mirror image");
        assertTrue(s.contains(o, new Vector(5.5, 64.5, 0.5)), "out to the side at the middle's height, under sqrt(5 / 0.15)");
        assertFalse(s.contains(o, new Vector(7, 64.5, 0.5)), "beyond the rim");
        double width = Math.sqrt(5 / 0.15);
        assertEquals(Math.max(width, 5), s.maxDistance(), 1e-9);
        List<BlockSpot> blocks = s.blocks(Mocks.WORLD, o, in, NO_NOISE);
        assertTrue(blocks.contains(new BlockSpot(0, 61, 0)));
        assertTrue(blocks.size() > 50);
        for (BlockSpot b : blocks) {
            assertTrue(Math.abs(b.y() + 0.5 - o.getY()) <= 6, b.toString());
        }
    }

    @Test
    void theDefaultShapeIsStoppedByStrongBlocks() {
        ExplosionShape s = new ExplosionShape.Vanilla(4, 16);
        Set<BlockSpot> open = new HashSet<>(s.blocks(Mocks.WORLD, o, in, NO_NOISE));
        assertTrue(open.contains(new BlockSpot(3, 64, 0)), "four blocks of yield reach about 4 blocks in the open");
        assertFalse(open.contains(new BlockSpot(9, 64, 0)));
        // a wall of an unbreakable-strong block right next to it keeps everything behind it
        for (int y = 60; y < 70; y++) {
            for (int z = -5; z <= 5; z++) {
                port.blocks.put(new BlockSpot(2, y, z), new BlockInfo("OBSIDIAN", 1200, false, false, true, false));
            }
        }
        Set<BlockSpot> walled = new HashSet<>(s.blocks(Mocks.WORLD, o, in, NO_NOISE));
        assertFalse(walled.contains(new BlockSpot(2, 64, 0)), "the obsidian itself takes all the strength");
        assertFalse(walled.contains(new BlockSpot(3, 64, 0)), "nothing behind it is reached");
        assertTrue(walled.contains(new BlockSpot(-2, 64, 0)), "the other side is open");
        assertTrue(new ExplosionShape.Vanilla(0.05, 16).blocks(Mocks.WORLD, o, in, NO_NOISE).isEmpty(),
                "too small to break anything");
    }

    @Test
    void entitiesAreThoseInsideTheShape() {
        LivingEntity near = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 2, 64, 0, 20);
        LivingEntity far = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 6, 64, 0, 20);
        port.entities.add(near);
        port.entities.add(far);
        assertEquals(List.of(near), new ExplosionShape.Sphere(3).entities(Mocks.WORLD, o, in));
        assertEquals(List.of(near, far), new ExplosionShape.Sphere(7).entities(Mocks.WORLD, o, in));
        assertEquals(List.of(near), new ExplosionShape.Cube(5, 4).entities(Mocks.WORLD, o, in));
        assertEquals(List.of(near, far), new ExplosionShape.Vanilla(4, 16).entities(Mocks.WORLD, o, in),
                "the default shape reaches yield x 2 + 1");
    }
}
