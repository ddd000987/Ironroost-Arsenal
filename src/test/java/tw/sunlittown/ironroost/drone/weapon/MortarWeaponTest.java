package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The mortar's shell on its way. */
class MortarWeaponTest {

    private static void fire(FakeShot shot) {
        assertEquals(1, new MortarWeapon().fire(shot));
        assertEquals(1, shot.fired, "paid when it is launched");
        assertEquals(1, shot.shootEffects);
    }

    private static Location blast(FakeShot shot) {
        assertEquals(1, shot.visuals.blasts.size(), "it explodes once");
        return shot.visuals.blasts.getFirst().at();
    }

    @Test
    void theShellRisesAboveBothEndsAndComesDownWhereTheTargetStoodThoughItWalkedAway() {
        for (double y : new double[] {50, 64, 75}) {
            FakeShot shot = new FakeShot();
            FakeShot.Mob walker = shot.target(20, y, 0);
            fire(shot);
            walker.at = new Location(Mocks.WORLD, 20, y, 12);
            List<Location> way = shot.fly(200);
            double top = way.stream().mapToDouble(Location::getY).max().orElseThrow();
            assertTrue(top > Math.max(65, y) + 3, "it is lobbed: " + top);
            Location at = blast(shot);
            assertEquals(0, at.distance(new Location(Mocks.WORLD, 20, y, 0)), 0.5, "where it stood: " + at);
            assertTrue(shot.strikes.isEmpty(), "it walked out of the blast");
        }
    }

    @Test
    void aTargetThatStandsStillIsHitOnceAndSoIsWhoeverStandsBesideIt() {
        FakeShot shot = new FakeShot();
        shot.target(15, 64, 0);
        shot.mob(16, 64, 1);
        FakeShot.Mob spared = shot.mob(15, 64, 1);
        shot.forbidden = e -> e == spared.entity;
        fire(shot);
        shot.fly(200);
        assertEquals(2, shot.strikes.size());
        assertEquals(2, shot.strikes.stream().map(FakeShot.Strike::target).distinct().count());
        assertTrue(shot.launched.getFirst().step(), "it stays over");
        assertEquals(1, shot.visuals.blasts.size());
        assertEquals(2, shot.strikes.size());
    }

    @Test
    void theShellStillExplodesWhenItsTargetMayNoLongerBeHurt() {
        FakeShot shot = new FakeShot();
        shot.target(15, 64, 0);
        fire(shot);
        shot.forbidden = e -> true;
        shot.fly(200);
        blast(shot);
        assertTrue(shot.strikes.isEmpty());
    }

    /** A wall across the way at x = 8 that is {@code top} high. */
    private static FakeShot walled(double top) {
        FakeShot shot = new FakeShot();
        shot.target(16, 64, 0);
        shot.blocked = (a, b) -> {
            if (a.getX() >= 8 || b.getX() < 8) {
                return false;
            }
            double share = (8 - a.getX()) / (b.getX() - a.getX());
            return a.getY() + share * (b.getY() - a.getY()) < top;
        };
        return shot;
    }

    @Test
    void itPassesOverALowWall() {
        FakeShot shot = walled(67);
        fire(shot);
        shot.fly(200);
        assertTrue(blast(shot).getX() > 14, "on the other side");
        assertEquals(1, shot.strikes.size());
    }

    @Test
    void itExplodesInFrontOfAHighWall() {
        FakeShot shot = walled(200);
        fire(shot);
        shot.fly(200);
        assertTrue(blast(shot).getX() < 8, "never behind or inside it");
        assertEquals(8, blast(shot).getX(), 0.3, "but close to it");
        assertTrue(shot.strikes.isEmpty());
    }

    @Test
    void afterTheTimeLimitItExplodesWhereItIs() {
        FakeShot shot = new FakeShot();
        shot.settings.set("mortar.max-flight-ticks", 10);
        shot.target(30, 64, 0);
        fire(shot);
        assertEquals(10, shot.fly(200).size());
        assertTrue(blast(shot).getX() < 20 && blast(shot).getY() > 66, "in the air: " + blast(shot));
    }

    @Test
    void droneAndTargetAtTheSamePoint() {
        FakeShot shot = new FakeShot();
        shot.target(0, 65, 0);
        fire(shot);
        shot.fly(5);
        assertTrue(Double.isFinite(blast(shot).lengthSquared()));
        assertEquals(0, blast(shot).distance(shot.muzzle), 1);
        assertEquals(1, shot.strikes.size());
    }

    @Test
    void sillyNumbersStillGiveAShellThatComesDown() {
        for (double silly : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -5, 0, 1e30}) {
            FakeShot shot = new FakeShot();
            for (String key : List.of("arc-height", "arc-per-block", "gravity", "trigger-distance", "max-flight-ticks")) {
                shot.settings.set("mortar." + key, silly);
            }
            shot.target(15, 64, 0);
            fire(shot);
            for (Location at : shot.fly(1300)) {
                assertTrue(Double.isFinite(at.lengthSquared()), silly + ": " + at);
            }
            blast(shot);
        }
    }

    @Test
    void theTrailCanBeSwitchedOff() {
        for (String off : List.of("NONE", "none", "")) {
            FakeShot shot = new FakeShot();
            shot.settings.set("mortar.trail-particle", off);
            shot.target(15, 64, 0);
            fire(shot);
            shot.fly(200);
            assertTrue(shot.visuals.particles.isEmpty(), "'" + off + "'");
        }
        FakeShot shot = new FakeShot();
        shot.settings.set("mortar.trail-particle", "FLAME");
        shot.target(15, 64, 0);
        fire(shot);
        shot.fly(200);
        assertTrue(shot.visuals.particles.contains("FLAME"));
    }

    @Test
    void onlyWhatWasLaunchedIsPaidFor() {
        FakeShot shot = new FakeShot();
        shot.room = 2;
        shot.target(10, 64, 0);
        shot.target(12, 64, 0);
        shot.target(14, 64, 0);
        assertEquals(2, new MortarWeapon().fire(shot));
        assertEquals(2, shot.fired);
        assertEquals(1, shot.shootEffects, "one sound for one action");

        FakeShot full = new FakeShot();
        full.room = 0;
        full.target(10, 64, 0);
        assertEquals(0, new MortarWeapon().fire(full));
        assertEquals(0, full.fired);
        assertEquals(0, full.shootEffects);
    }
}
