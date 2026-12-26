package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.platform.Motor;
import tw.sunlittown.turrets.testkit.FakeVisuals;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The flame and the smoke behind rockets and missiles. */
class MotorTest {

    private static final String SMOKE = "CAMPFIRE_COSY_SMOKE";

    @TempDir
    Path dir;

    @Test
    void itSmokesOnlyAwayFromWhoFiredIt() {
        FakeVisuals v = new FakeVisuals();
        Location at = new Location(Mocks.WORLD, 0, 70, 0);
        Motor.trail(v, "motor", at, new Vector(0, 0, 2), new Vector(0, 0, 2), 2);
        assertEquals(List.of(), v.particles);
        v.particles.clear();
        Motor.trail(v, "MOTOR", at, new Vector(0, 0, 2.4), new Vector(0, 0, 2.4), 7);
        assertEquals(List.of(SMOKE, SMOKE, SMOKE), v.particles);
        v.particles.clear();
        Motor.trail(v, "SMOKE", at, new Vector(0, 0, 2), new Vector(0, 0, 2), 6);
        assertEquals(List.of("SMOKE"), v.particles, "any other name is a particle");
    }

    @Test
    void theSmokeFollowsTheWayItCameThroughATurn() {
        FakeVisuals v = new FakeVisuals();
        Motor.trail(v, "motor", new Location(Mocks.WORLD, 0, 68, 2), new Vector(0, -2, 0), new Vector(0, 0, 2), 9);
        assertFalse(v.particlesAt.isEmpty());
        for (Location at : v.particlesAt) {
            assertEquals(70, at.getY(), 1e-6, "level, where it still flew level");
            assertTrue(at.getZ() < 2);
        }
    }

    @Test
    void aRocketBurnsOnItsWay() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.hold("rocket-launcher", 1);
        b.pull();
        b.ticks(8);
        assertEquals(1, b.w.port().bulletEvents.stream().filter(e -> e.startsWith("burn ")).count());
        assertTrue(b.w.platform.visuals.particles.contains(SMOKE));
    }

    @Test
    void theBundledMissilesHaveOne() {
        for (String[] w : new String[][] {{"anti_air", "missile"}, {"faf_missile", "homing_missile"}}) {
            var in = getClass().getResourceAsStream("/weapons/" + w[0] + ".yml");
            assertNotNull(in);
            var y = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(Motor.is(y.getString(w[1] + ".trail-particle")), w[0]);
        }
    }
}
