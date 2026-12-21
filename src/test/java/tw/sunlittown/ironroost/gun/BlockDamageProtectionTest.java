package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.explode.BlockInfo;
import tw.sunlittown.ironroost.gun.explode.BlockSpot;
import tw.sunlittown.turrets.testkit.FakeHook;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G05: explosions and blocks (plan 5.3, user decision D5): nothing breaks unless config.yml {@code guns.block-damage} is
 * true; then only blocks every protection plugin lets the shooter build on, and that the server's explode event leaves
 * in, break; containers, unbreakable and {@code cancel}-listed blocks never do; broken blocks come back after the
 * gun's delay (lowest first), and at once when the plugin stops; a block a player put in the crater meanwhile stays.
 */
class BlockDamageProtectionTest {

    @TempDir
    Path dir;

    BlastWorld world(boolean blockDamage) {
        BlastWorld b = new BlastWorld(dir, blockDamage ? List.of("block-damage: true") : List.of());
        b.stoneWall(10);
        return b;
    }

    /** Fires the rocket launcher at the wall and waits for the blast. */
    GunExplosions.Report fireAtWall(BlastWorld b) {
        b.hold("rocket-launcher", 1);
        b.w.port().look(b.ann.player, 0, 3);
        b.pull();
        assertTrue(b.untilBlast(40) > 0, "the rocket went off");
        return b.blasts().getLast();
    }

    int wallLeft(BlastWorld b) {
        int n = 0;
        for (int x = -3; x <= 3; x++) {
            for (int y = 64; y <= 67; y++) {
                if (b.stoneAt(x, y, 10)) {
                    n++;
                }
            }
        }
        return n;
    }

    @Test
    void offByDefaultNothingBreaks() {
        BlastWorld b = world(false);
        assertFalse(b.guns().explosions().blockDamage(), "config.yml guns.block-damage defaults to false (D5)");
        GunExplosions.Report r = fireAtWall(b);
        assertEquals(0, r.blocksBroken());
        assertEquals("block-damage-off", r.blocksRefusal());
        assertEquals(28, wallLeft(b));
        assertEquals(0, b.w.port().explodeEvents, "not even asked about");
    }

    @Test
    void switchedOnTheWallBreaksAndComesBackLowestFirst() {
        BlastWorld b = world(true);
        GunExplosions.Report r = fireAtWall(b);
        assertTrue(r.blocksBroken() > 0, "blocks broke");
        assertEquals(1, b.w.port().explodeEvents, "the server's explode event was asked once");
        int left = wallLeft(b);
        assertEquals(28 - r.blocksBroken(), left);
        assertEquals(r.blocksBroken(), b.guns().explosions().waitingToRegenerate());
        b.ticks(299);
        assertEquals(left, wallLeft(b), "nothing comes back before regenerate.after-ticks (300)");
        b.ticks(400);
        assertEquals(28, wallLeft(b), "all of it came back");
        List<BlockSpot> order = b.w.port().blocksRestored;
        for (int i = 1; i < order.size(); i++) {
            assertTrue(order.get(i - 1).y() <= order.get(i).y(), "lower layers first: " + order);
        }
    }

    @Test
    void aProtectionPluginsNoKeepsItsBlocks() {
        BlastWorld b = world(true);
        FakeHook lands = new FakeHook("Lands");
        for (int x = -3; x <= 3; x++) {
            lands.noBuild.add(x + ",10"); // Ann may not build anywhere on the wall
        }
        b.w.platform.extraHooks.add(lands);
        b.w.core.turrets().reload();
        GunExplosions.Report r = fireAtWall(b);
        assertEquals(0, r.blocksBroken());
        assertEquals(28, wallLeft(b));
        assertTrue(lands.buildCalls > 0, "every block was put to the plugin");
    }

    @Test
    void aProtectionPluginWhoseCallsFailBreaksNothing() {
        BlastWorld b = world(true);
        FakeHook gp = new FakeHook("GriefPrevention");
        gp.failing = true;
        b.w.platform.extraHooks.add(gp);
        b.w.core.turrets().reload();
        assertEquals(0, fireAtWall(b).blocksBroken());
        assertEquals(28, wallLeft(b));
    }

    @Test
    void onlyTheBlocksAPluginAllowsBreak() {
        BlastWorld b = world(true);
        FakeHook towny = new FakeHook("Towny");
        towny.noBuild.add("0,10"); // the middle column belongs to someone else
        b.w.platform.extraHooks.add(towny);
        b.w.core.turrets().reload();
        GunExplosions.Report r = fireAtWall(b);
        assertTrue(r.blocksBroken() > 0);
        for (int y = 64; y <= 67; y++) {
            assertTrue(b.stoneAt(0, y, 10), "the protected column stands at y " + y);
        }
    }

    @Test
    void theExplodeEventCanTakeBlocksOutOrCancelIt() {
        BlastWorld b = world(true);
        b.w.port().eventKeeps = Set.of();
        assertEquals(0, fireAtWall(b).blocksBroken(), "cancelled by another plugin");
        assertEquals(28, wallLeft(b));

        BlastWorld c = new BlastWorld(dir.resolve("again"), List.of("block-damage: true"));
        c.stoneWall(10);
        c.w.port().eventKeeps = Set.of(new BlockSpot(0, 65, 10));
        GunExplosions.Report r = fireAtWall(c);
        assertEquals(1, r.blocksBroken(), "only the block the event left in");
        assertFalse(c.stoneAt(0, 65, 10));
    }

    @Test
    void containersAndCancelListedBlocksNeverBreak() {
        BlastWorld b = world(true);
        BlockSpot chest = new BlockSpot(0, 65, 9), bedrock = new BlockSpot(1, 65, 9);
        b.w.port().blocks.put(chest, new BlockInfo("CHEST", 2.5f, false, false, false, true));
        b.w.port().blocks.put(bedrock, new BlockInfo("BEDROCK", 3600000, false, false, true, false));
        fireAtWall(b);
        assertTrue(b.w.port().blocks.containsKey(chest), "blocks with contents are kept");
        assertTrue(b.w.port().blocks.containsKey(bedrock), "\"BEDROCK cancel\" in the gun file");
    }

    @Test
    void stoppingThePluginPutsTheBlocksBackNow() {
        BlastWorld b = world(true);
        assertTrue(fireAtWall(b).blocksBroken() > 0);
        b.guns().stop();
        assertEquals(28, wallLeft(b), "a restart never leaves a crater that was meant to come back");
        assertEquals(0, b.guns().explosions().waitingToRegenerate());
    }

    @Test
    void aBlockPutInTheCraterMeanwhileIsKept() {
        BlastWorld b = world(true);
        fireAtWall(b);
        List<BlockSpot> gone = new ArrayList<>(b.w.port().broken);
        assertFalse(gone.isEmpty());
        BlockSpot placed = gone.getFirst();
        BlockInfo dirt = new BlockInfo("DIRT", 0.5f, false, false, true, false);
        b.w.port().blocks.put(placed, dirt);
        b.ticks(700);
        assertSame(dirt, b.w.port().blocks.get(placed), "the player's block isn't replaced");
        assertFalse(b.w.port().blocksRestored.contains(placed));
    }

    @Test
    void aGunWithoutBlockDamageBreaksNothingEvenWhenSwitchedOn() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: true"), new String[] {"popper.yml", """
                shoot:
                  mode: semi
                  projectile-speed: 30
                  projectile: {gravity: 0, range: 50, trail: ""}
                reload:
                  ammo: none
                explosion:
                  shape: sphere
                  radius: 3
                """});
        b.stoneWall(10);
        b.hold("popper", 1);
        b.pull();
        assertTrue(b.untilBlast(40) > 0);
        GunExplosions.Report blast = b.blasts().getLast();
        // Ann stands at x = 0, on the edge between two columns of the wall: the shot must still meet the wall's face,
        // so the blast really is next to blocks it could break (G06 review: the fake world's ray used to come out at
        // NaN there, and the test passed without the blast being anywhere near the wall)
        assertTrue(Double.isFinite(blast.at().getX()) && Double.isFinite(blast.at().getY())
                && Double.isFinite(blast.at().getZ()), "the blast is somewhere: " + blast.at());
        assertEquals(10.0, blast.at().getZ(), 0.1, "the shell bursts on the wall's face");
        assertEquals(0.0, blast.at().getX(), 1e-6);
        assertTrue(b.stoneAt(0, 65, 10) && b.stoneAt(-1, 65, 10), "stone within the radius on both sides of the edge");
        assertEquals("gun-breaks-no-blocks", blast.blocksRefusal());
        assertEquals(0, blast.blocksBroken());
        assertEquals(28, wallLeft(b));
    }
}
