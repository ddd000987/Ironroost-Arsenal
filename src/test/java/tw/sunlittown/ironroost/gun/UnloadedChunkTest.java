package tw.sunlittown.ironroost.gun;

import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tw.sunlittown.ironroost.gun.projectile.Bullet;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What guns send off ends where no chunk is loaded: the server takes the hills there for air. Ann looks to the south. */
class UnloadedChunkTest {

    private static final Vector SOUTH = new Vector(0, 0, 1);
    /** The chunk from z = 16 to 32. */
    private static final String NEXT = "world:0:1";

    @TempDir
    Path dir;
    BlastWorld b;

    @BeforeEach
    void setUp() {
        b = new BlastWorld(dir, List.of());
    }

    private double reach(double x, double z, Vector way, double distance) {
        return b.guns().bulletWorld().reach(Mocks.WORLD, new Vector(x, 65, z), way.clone().normalize(), distance);
    }

    @Test
    void theWayEndsAtTheFirstChunkThatIsNotLoaded() {
        assertEquals(100, reach(0.5, 0.5, SOUTH, 100), 1e-9);
        b.w.platform.unloadedChunks.add(NEXT);
        assertEquals(15.5, reach(0.5, 0.5, SOUTH, 100), 1e-9);
        assertEquals(10, reach(0.5, 0.5, SOUTH, 10), 1e-9, "it doesn't get there");
        assertEquals(0, reach(0.5, 20, SOUTH, 5), 1e-9, "it is in there");
        assertEquals(8, reach(0.5, 40, new Vector(0, 0, -1), 100), 1e-9, "from the other side");
        assertEquals(100, reach(20, 0.5, SOUTH, 100), 1e-9, "past it");
        assertEquals(50, reach(0.5, 0.5, new Vector(0, 1, 0), 50), 1e-9, "straight up");
        // slantwise: into the chunk to the east at x = 16, then into the one south of that at z = 16
        assertEquals(100, reach(8, 4, new Vector(1, 0, 1), 100), 1e-9);
        b.w.platform.unloadedChunks.add("world:1:1");
        assertEquals(12 * Math.sqrt(2), reach(8, 4, new Vector(1, 0, 1), 100), 1e-9);
        assertEquals(100, reach(-0.5, -0.5, new Vector(-1, 0, -1), 100), 1e-9);
    }

    @Test
    void nothingBeyondIsHit() {
        b.zombie(0.5, 64, 40);
        BulletWorld world = b.guns().bulletWorld();
        Vector eye = new Vector(0.5, 65, 0.5);
        assertNotNull(world.trace(Mocks.WORLD, eye, SOUTH, 100, 0.1, b.ann.id));
        b.w.platform.unloadedChunks.add(NEXT);
        assertNull(world.trace(Mocks.WORLD, eye, SOUTH, 100, 0.1, b.ann.id));
    }

    @Test
    void aFlyingBulletEndsThere() {
        b.w.platform.unloadedChunks.add(NEXT);
        ProjectileSpec spec = b.w.type("rifle").shoot().fire().projectile().withSpeed(20);
        Bullet<String> bullet = new Bullet<>(1, Mocks.WORLD, b.ann.id, new Vector(0.5, 65, 14.5), SOUTH, spec, "");
        Bullet.Step step = null;
        for (int i = 0; i < 10 && (step == null || !step.over()); i++) {
            step = bullet.tick(b.guns().bulletWorld());
        }
        assertTrue(step.over());
        assertNull(step.hit());
        assertEquals(16, bullet.position().getZ(), 1e-6);
        assertEquals(1.5, bullet.travelled(), 0.01, "it falls a little on the way");
    }

    @ParameterizedTest
    @ValueSource(strings = {"grenade", "cluster-grenade", "airstrike", "rocket-launcher"})
    void anExplosiveIsGoneWithoutGoingOff(String gun) {
        b.ann.at(0.5, 64, 12);
        b.w.platform.unloadedChunks.add(NEXT);
        b.hold(gun, 2);
        b.pull();
        assertEquals(1, b.guns().explosions().flying().size());
        for (int i = 0; i < 200; i++) {
            b.guns().explosions().flying().forEach(e -> assertTrue(e.position().getZ() <= 16 + 1e-6, "at " + e.position()));
            b.ticks(1);
        }
        assertEquals(0, b.guns().explosions().flying().size());
        assertEquals(0, b.guns().explosions().wavesWaiting());
        assertTrue(b.blasts().isEmpty());
        List<String> seen = b.w.port().bulletEvents;
        assertEquals(1, seen.stream().filter(e -> e.startsWith("show ")).count());
        assertEquals(1, seen.stream().filter(e -> e.startsWith("hide ")).count(), "nothing is left to be seen");
    }

    @Test
    void aGuidedMissileIsGoneThereToo() {
        b.zombie(0.5, 64, 30);
        b.hold("guided-launcher", 1);
        b.w.port().look(b.ann.player, 0, 1);
        for (int i = 0; i < 80; i++) {
            if (i % 4 == 0) {
                b.pull(); // held down
            }
            b.ticks(1);
        }
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        assertEquals(1, b.guns().explosions().flying().size());
        b.w.platform.unloadedChunks.add(NEXT);
        b.ticks(200);
        assertEquals(0, b.guns().explosions().flying().size());
        assertTrue(b.blasts().isEmpty(), "unlike one that runs out of fuel");
    }

    @Test
    void aTurretInAnUnloadedChunkIsSpared() {
        var type = b.w.core.turrets().types().get("rapid");
        BlockPos pos = new BlockPos("world", 0, 64, 17);
        b.w.platform.putBlock(pos, type.block());
        Turret t = b.w.core.turrets().service().place(b.w.join("Bob").player, type, pos);
        assertNotNull(t);
        b.w.platform.unloadedChunks.add(NEXT);
        b.hold("rifle", 1);
        b.pull();
        b.ticks(5);
        blast();
        assertEquals(0, TurretTowerTest.taken(b, t));
        assertNull(b.w.core.turrets().towers().hit("world", new Vector(0.5, 65.6, 0), SOUTH, 50));

        b.w.platform.unloadedChunks.clear();
        b.pull();
        b.ticks(5);
        double shot = TurretTowerTest.taken(b, t);
        assertTrue(shot > 0, "the bullet hits it once it is loaded");
        blast();
        assertTrue(TurretTowerTest.taken(b, t) > shot, "and so does the blast");
    }

    /** Right in front of the turret, in the chunk that is loaded. */
    private void blast() {
        GunTurretInteractionTest.blast(b, b.ann, "rocket-launcher", new Vector(0, 65.6, 0), new Vector(0.5, 64.5, 15.5));
    }
}
