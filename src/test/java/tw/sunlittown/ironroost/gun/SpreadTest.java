package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.gun.shoot.FireSpec;
import tw.sunlittown.ironroost.gun.shoot.Spread;
import tw.sunlittown.ironroost.gun.shoot.SpreadSpec;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** G02: where shots go (WeaponMechanics' Spread and Modify_Spread_When). */
class SpreadTest {

    @Test
    void theLookDirectionFollowsMinecraftsYawAndPitch() {
        assertVector(new Vector(0, 0, 1), Spread.look(0, 0), "yaw 0 looks south (+z)");
        assertVector(new Vector(-1, 0, 0), Spread.look(90, 0), "yaw 90 looks west (-x)");
        assertVector(new Vector(0, 1, 0), Spread.look(0, -90), "pitch -90 looks straight up");
        assertVector(new Vector(0, -1, 0), Spread.look(0, 90), "pitch 90 looks down");
    }

    @Test
    void noSpreadShootsExactlyWhereThePlayerLooks() {
        assertVector(Spread.look(30, -10), Spread.direction(30, -10, 0, new SplittableRandom(1)), "spread 0");
    }

    @Test
    void eachAxisStraysByUpToTheSpreadBeforeNormalising() {
        SplittableRandom check = new SplittableRandom(7);
        SplittableRandom used = new SplittableRandom(7);
        double s = 0.05;
        for (int i = 0; i < 200; i++) {
            Vector look = Spread.look(0, 0);
            double rx = -s + check.nextDouble() * 2 * s;
            double ry = -s + check.nextDouble() * 2 * s;
            double rz = -s + check.nextDouble() * 2 * s;
            Vector expected = look.add(new Vector(rx, ry, rz)).normalize();
            assertVector(expected, Spread.direction(0, 0, s, used), "the same maths as WeaponMechanics");
        }
    }

    @Test
    void wideSpreadScattersMoreThanNarrow() {
        double narrow = meanAngle(0.0195);
        double wide = meanAngle(0.0585);
        assertTrue(narrow > 0);
        assertTrue(wide > narrow * 2.5, narrow + " vs " + wide);
        assertTrue(Math.toDegrees(meanAngle(0.039)) < 3.5, "an assault rifle stays within a few degrees");
    }

    private static double meanAngle(double spread) {
        SplittableRandom r = new SplittableRandom(3);
        double sum = 0;
        for (int i = 0; i < 2000; i++) {
            sum += Spread.direction(0, 0, spread, r).angle(new Vector(0, 0, 1));
        }
        return sum / 2000;
    }

    @Test
    void situationsMultiplyTheBaseSpread() {
        SpreadSpec rifle = new SpreadSpec(3.9, Map.of(GunSituation.SNEAKING, 0.5, GunSituation.ZOOMING, 0.5,
                GunSituation.IN_MIDAIR, 1.5));
        assertEquals(0.039, rifle.spreadFor(Set.of()), 1e-12, "WeaponMechanics divides Base_Spread by 100");
        assertEquals(0.0195, rifle.spreadFor(EnumSet.of(GunSituation.SNEAKING)), 1e-12, "crouching halves it");
        assertEquals(0.00975, rifle.spreadFor(EnumSet.of(GunSituation.SNEAKING, GunSituation.ZOOMING)), 1e-12,
                "crouching and aiming");
        assertEquals(0.0585, rifle.spreadFor(EnumSet.of(GunSituation.IN_MIDAIR)), 1e-12, "jumping adds half");
        assertEquals(0.039, rifle.spreadFor(EnumSet.of(GunSituation.WALKING)), 1e-12, "not listed: no change");
    }

    @Test
    void theShootSectionIsReadWithWarningsForWrongValues() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("shoot.shots-per-second", 15);
        y.set("shoot.spread.base", 2.5);
        y.set("shoot.spread.sneaking", "half");
        y.set("shoot.projectiles-per-shot", 0);
        y.set("shoot.burst.shots", 4);
        y.set("shoot.projectile.look", "glitter");
        List<String> problems = new ArrayList<>();
        FireSpec f = FireSpec.read(new GunReader("guns/x.yml", y, problems));
        assertEquals(15, f.shotsPerSecond());
        assertEquals(2.5, f.spread().base(), 1e-9);
        assertEquals(1.0, f.spread().multipliers().get(GunSituation.SNEAKING), 1e-9, "a wrong multiplier changes nothing");
        assertEquals(1, f.projectilesPerShot());
        assertEquals(4, f.burstShots());
        assertEquals(tw.sunlittown.ironroost.gun.projectile.ProjectileSpec.Look.NONE, f.projectile().look());
        assertEquals(3, problems.size(), problems.toString());
        assertTrue(problems.stream().allMatch(p -> p.startsWith("guns/x.yml shoot.")), problems.toString());
    }

    @Test
    void sneakingInGameTightensTheShots() {
        java.nio.file.Path dir;
        try {
            dir = java.nio.file.Files.createTempDirectory("spread");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        GunHolder h = s.holder();
        assertEquals(0.039, s.w.type("rifle").shoot().fire().spread().spreadFor(h.situations(s.ann.player, h.current())),
                1e-12);
        s.ann.sneaking = true;
        assertEquals(0.0195, s.w.type("rifle").shoot().fire().spread().spreadFor(h.situations(s.ann.player, h.current())),
                1e-12, "the holder's situations reach the spread");
    }

    static void assertVector(Vector expected, Vector actual, String why) {
        assertEquals(expected.getX(), actual.getX(), 1e-9, why + " x");
        assertEquals(expected.getY(), actual.getY(), 1e-9, why + " y");
        assertEquals(expected.getZ(), actual.getZ(), 1e-9, why + " z");
    }
}
