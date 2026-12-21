package tw.sunlittown.ironroost.gun;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tw.sunlittown.ironroost.gun.explode.BlockInfo;
import tw.sunlittown.ironroost.gun.explode.BlockSpot;
import tw.sunlittown.ironroost.gun.explode.ExplosionShape;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.explode.ExplosionWorld;
import tw.sunlittown.turrets.testkit.Mocks;

/**
 * Overall review part 5 (performance): explosions never load chunks from disk, at most a few go off in one tick, one
 * explosion looks at a bounded number of blocks, and the vanilla-style shape reads each block once.
 */
class R5PerformanceTest {

    @TempDir
    Path dir;

    /** An airstrike whose one wave drops 20 bombs that all land in the same tick. */
    static final String BIG_STRIKE = """
            config-version: 2
            item:
              material: red_dye
            shoot:
              trigger: right-click
              mode: semi
              modes: [semi]
              consume-item: true
              projectile-speed: 30
              projectile:
                gravity: 10
                range: 128
                max-ticks: 600
                trail: ""
                entity-collisions: false
            reload:
              trigger: none
              magazine: 1
              ammo: none
            explosion:
              shape: sphere
              radius: 2
              damage: 1
              detonation:
                on-spawn: true
                delay-ticks: 20
              airstrike:
                bombs: 20
                layers: 1
                delay-ticks: 20
                height: 30
                radius: 6
                fall-speed: 30
            damage:
              base: 1
            effects:
              explode:
                sounds: ["entity.generic.explode 1.0 1.0"]
            durability: 0
            """;

    private static int bangs(BlastWorld b) {
        return (int) b.w.platform.visuals.sounds.stream().filter(s -> s.contains("entity.generic.explode")).count();
    }

    @Test
    void atMostEightExplosionsGoOffInOneTickAndTheRestFollow() {
        BlastWorld b = new BlastWorld(dir, List.of(), new String[] {"big-strike.yml", BIG_STRIKE});
        b.hold("big-strike", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        int most = 0;
        for (int i = 0; i < 300 && bangs(b) < 20; i++) {
            int before = bangs(b);
            b.w.tick();
            most = Math.max(most, bangs(b) - before);
        }
        assertEquals(20, bangs(b), "every bomb went off in the end");
        assertEquals(GunExplosions.BLASTS_PER_TICK, most, "never more than " + GunExplosions.BLASTS_PER_TICK + " in a tick");
        assertEquals(0, b.guns().explosions().blastsWaiting());
    }

    @Test
    void waitingExplosionsOfAPlayerWhoLeftNeverGoOff() {
        BlastWorld b = new BlastWorld(dir, List.of(), new String[] {"big-strike.yml", BIG_STRIKE});
        b.hold("big-strike", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        for (int i = 0; i < 300 && b.guns().explosions().blastsWaiting() == 0; i++) {
            b.w.tick();
        }
        assertTrue(b.guns().explosions().blastsWaiting() > 0, "some bombs wait for their turn");
        int done = bangs(b);
        b.guns().playerLeft(b.ann.player);
        assertEquals(0, b.guns().explosions().blastsWaiting());
        b.ticks(20);
        assertEquals(done, bangs(b));
    }

    @Test
    void aBrokenBlockWhoseChunkIsUnloadedWaitsUntilItIsLoadedAgain() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: true"));
        b.stoneWall(10);
        b.hold("rocket-launcher", 1);
        b.w.port().look(b.ann.player, 0, 3);
        b.pull();
        assertTrue(b.untilBlast(40) > 0);
        List<BlockSpot> broken = List.copyOf(b.w.port().broken);
        assertTrue(!broken.isEmpty());
        b.w.port().unloaded.addAll(broken); // the players left and the chunk unloaded
        b.ticks(800);
        assertTrue(b.w.port().blocksRestored.isEmpty(), "nothing is put back into an unloaded chunk");
        assertEquals(broken.size(), b.guns().explosions().waitingToRegenerate());
        b.w.port().unloaded.clear(); // someone came back
        b.ticks((int) GunExplosions.REGENERATE_RETRY_TICKS + 200);
        assertEquals(broken.size(), b.w.port().blocksRestored.size(), "all of it came back once loaded");
        assertEquals(0, b.guns().explosions().waitingToRegenerate());
    }

    @Test
    void anUnloadedChunkIsAWallNothingBreaks() {
        assertTrue(BlockInfo.UNLOADED.kept());
        assertTrue(BlockInfo.UNLOADED.resistance() > 1_000_000, "stops every ray of the vanilla-style shape");
    }

    @Test
    void oneExplosionLooksAtTheBlocksNearestItsCentreOnly() {
        Vector at = new Vector(0.5, 64.5, 0.5);
        List<BlockSpot> few = List.of(new BlockSpot(0, 64, 0));
        assertSame(few, GunExplosions.nearest(few, at, 10), "a small shape as it is");
        List<BlockSpot> line = new ArrayList<>();
        for (int x = -50; x <= 50; x++) {
            line.add(new BlockSpot(x, 64, 0));
        }
        List<BlockSpot> kept = GunExplosions.nearest(line, at, 11);
        assertEquals(11, kept.size());
        for (BlockSpot s : kept) {
            assertTrue(Math.abs(s.x()) <= 5, "the nearest: " + s);
        }
    }

    @Test
    void shapesBiggerThanTheLimitsFallBackToTheirDefaults() {
        assertEquals("sphere radius=16.0", shape("radius: 16"));
        assertEquals("sphere radius=4.0", shape("radius: 20"));
        assertEquals("default yield=4.0", shape("shape: default", "yield: 12"));
        ExplosionShape.Vanilla v = (ExplosionShape.Vanilla) read("shape: default", "rays: 32").shape();
        assertEquals(16, v.rays());
        ExplosionShape.Parabola p = (ExplosionShape.Parabola) read("shape: parabola", "angle: 0.01").shape();
        assertEquals(0.15, p.angle(), 1e-9);
        ExplosionShape.Cube c = (ExplosionShape.Cube) read("shape: cube", "width: 64").shape();
        assertEquals(6, c.width(), 1e-9);
    }

    @Test
    void theVanillaStyleShapeReadsEachBlockOnce() {
        Map<BlockSpot, Integer> reads = new HashMap<>();
        ExplosionWorld counting = new ExplosionWorld() {
            public BlockInfo block(World world, int x, int y, int z) {
                reads.merge(new BlockSpot(x, y, z), 1, Integer::sum);
                return y < 64 ? new BlockInfo("STONE", 6, false, false, true, false) : BlockInfo.AIR;
            }

            public boolean blocked(World world, Vector a, Vector b) {
                return false;
            }

            public List<LivingEntity> nearby(World world, Vector center, double reach) {
                return List.of();
            }
        };
        List<BlockSpot> blocks = new ExplosionShape.Vanilla(4, 16).blocks(Mocks.WORLD, new Vector(0.5, 64.5, 0.5),
                counting, () -> 0L);
        assertTrue(!blocks.isEmpty());
        assertTrue(reads.values().stream().allMatch(n -> n == 1), "no block read twice");
    }

    private static String shape(String... lines) {
        ExplosionShape s = read(lines).shape();
        return switch (s) {
            case ExplosionShape.Sphere sp -> "sphere radius=" + sp.radius();
            case ExplosionShape.Vanilla v -> "default yield=" + v.yield();
            default -> s.toString();
        };
    }

    private static ExplosionSpec read(String... lines) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("explosion.shape", "sphere");
        for (String l : lines) {
            int i = l.indexOf(':');
            String v = l.substring(i + 1).trim();
            Object value = v.matches("-?[0-9.]+") ? (Object) Double.valueOf(v) : v;
            if (v.matches("-?[0-9]+")) {
                value = Integer.valueOf(v);
            }
            y.set("explosion." + l.substring(0, i).trim(), value);
        }
        return ExplosionSpec.PART.read(new GunReader("x.yml", y, new ArrayList<>()));
    }
}
