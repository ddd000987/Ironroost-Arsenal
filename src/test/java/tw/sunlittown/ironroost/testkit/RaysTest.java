package tw.sunlittown.ironroost.testkit;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G06 review: the fake worlds' rays. Bukkit's {@link BoundingBox#rayTrace} answers NaN coordinates for a ray running
 * exactly along a side plane of the box; {@link Rays} answers like the server's block tracing there and like Bukkit
 * everywhere else.
 */
class RaysTest {

    @Test
    void bukkitAnswersNaNForARayAlongASidePlaneAndRaysDoesNot() {
        BoundingBox block = new BoundingBox(0, 64, 10, 1, 65, 11);
        Vector start = new Vector(0, 64.5, 0);
        Vector dir = new Vector(0, 0, 1);
        RayTraceResult bukkit = block.rayTrace(start, dir, 50);
        assertNotNull(bukkit);
        assertTrue(Double.isNaN(bukkit.getHitPosition().getX()), "the case the fake world used to fall into");

        RayTraceResult ours = Rays.trace(block, start, dir, 50);
        assertNotNull(ours, "a ray at x = 0.0 is in block 0: it meets it");
        assertEquals(new Vector(0, 64.5, 10), ours.getHitPosition());
        assertEquals(BlockFace.NORTH, ours.getHitBlockFace());
        // the block's other side plane too, and a ray beside the box misses
        assertNotNull(Rays.trace(block, new Vector(1, 64.5, 0), dir, 50));
        assertNull(Rays.trace(block, new Vector(1.0001, 64.5, 0), dir, 50));
        assertNull(Rays.trace(block, new Vector(0.5, 64.5, 0), dir, 9.9), "too far");
    }

    @Test
    void everywhereElseItAnswersWhatBukkitAnswers() {
        Random r = new Random(6);
        BoundingBox box = new BoundingBox(-1.5, 2, -3, 2.25, 4.5, 1);
        int hits = 0;
        for (int i = 0; i < 20_000; i++) {
            Vector start = new Vector(r.nextDouble() * 20 - 10, r.nextDouble() * 20 - 7, r.nextDouble() * 20 - 10);
            Vector dir = new Vector(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
            if (i % 4 == 0) {
                dir.setY(0); // flat rays, which take the zero-component path
            }
            if (dir.lengthSquared() < 1e-9) {
                continue;
            }
            double max = r.nextDouble() * 30;
            RayTraceResult a = box.rayTrace(start, dir, max);
            RayTraceResult b = Rays.trace(box, start, dir, max);
            assertEquals(a == null, b == null, "start " + start + " dir " + dir);
            if (a != null) {
                hits++;
                assertEquals(0, a.getHitPosition().distance(b.getHitPosition()), 1e-9);
                assertEquals(a.getHitBlockFace(), b.getHitBlockFace());
            }
        }
        assertTrue(hits > 300, "enough hits compared: " + hits);
    }
}
