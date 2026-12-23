package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** The missile on its way: what it follows, and every way it can end. */
class HomingMissileWeaponTest {

    private static DroneShot.Projectile fire(FakeShot shot) {
        assertEquals(1, new HomingMissileWeapon().fire(shot));
        assertEquals(1, shot.fired, "paid when it is launched");
        assertEquals(1, shot.shootEffects);
        return shot.launched.getFirst();
    }

    private static void steps(DroneShot.Projectile p, int n) {
        for (int i = 0; i < n; i++) {
            assertFalse(p.step(), "still flying after " + i + " ticks");
        }
    }

    @Test
    void itTurnsAfterATargetThatTurnsAndHitsIt() {
        FakeShot shot = new FakeShot();
        FakeShot.Mob runner = shot.target(12, 64, 0);
        DroneShot.Projectile p = fire(shot);
        boolean over = false;
        for (int tick = 0; tick < 100 && !over; tick++) {
            // sideways first, then back past the drone
            runner.at.add(tick < 15 ? 0 : -0.3, 0, tick < 15 ? 0.3 : 0);
            Location before = p.location();
            over = p.step();
            assertTrue(before.distance(p.location()) <= 0.8 + 1e-9, "one speed");
        }
        assertTrue(over);
        assertEquals(1, shot.visuals.blasts.size());
        assertEquals(1, shot.strikes.size());
        assertSame(runner.entity, shot.strikes.getFirst().target());
    }

    @Test
    void itReachesATargetThatStartsBehindItOrInsideItsTurningCircle() {
        for (double turn : new double[] {5, 15, 25, 180}) {
            for (double side = -6; side <= 6; side += 0.5) {
                FakeShot shot = new FakeShot();
                shot.settings.set("homing_missile.turn-degrees", turn);
                shot.settings.set("homing_missile.max-flight-ticks", 1000);
                FakeShot.Mob m = shot.target(30, 64, 0);
                DroneShot.Projectile p = fire(shot);
                steps(p, 10);
                m.at = new Location(Mocks.WORLD, 8 + side, 64, side);
                if (turn >= 15) {
                    shot.fly(120);
                    assertEquals(1, shot.strikes.size(), turn + " degrees, " + side);
                } else {
                    shot.fly(1000);
                }
            }
        }
    }

    @Test
    void itNeverTurnsAfterAnybodyElse() {
        FakeShot shot = new FakeShot();
        shot.target(20, 64, 0);
        shot.mob(8, 64, 4);
        DroneShot.Projectile p = fire(shot);
        while (!p.step()) {
            assertEquals(0, p.location().getZ(), 1e-6);
        }
        assertEquals(19, p.location().getX(), 1.5);
    }

    @Test
    void whenTheTargetDiedASettingChoosesHowItEnds() {
        FakeShot shot = new FakeShot();
        FakeShot.Mob m = shot.target(15, 64, 0);
        FakeShot.Mob close = shot.mob(5, 64, 2);
        DroneShot.Projectile p = fire(shot);
        steps(p, 6);
        Location was = p.location();
        m.die();
        assertTrue(p.step());
        assertEquals(1, shot.visuals.blasts.size(), "it explodes");
        assertEquals(was, shot.visuals.blasts.getFirst().at(), "where it is");
        assertEquals(List.of(close.entity), shot.strikes.stream().map(FakeShot.Strike::target).toList());

        FakeShot fade = new FakeShot();
        fade.settings.set("homing_missile.when-target-dies", "fade");
        FakeShot.Mob other = fade.target(15, 64, 0);
        fade.mob(5, 64, 2);
        DroneShot.Projectile q = fire(fade);
        steps(q, 6);
        other.die();
        assertTrue(q.step());
        assertTrue(fade.visuals.blasts.isEmpty());
        assertTrue(fade.strikes.isEmpty());
    }

    @Test
    void whenTheTargetLeftItFallsAwayQuietly() {
        List<java.util.function.BiConsumer<FakeShot, FakeShot.Mob>> ways = List.of(
                (s, m) -> m.valid = false,
                (s, m) -> { m.valid = false; m.dead = true; }, // a player who quit counts as dead, but has health left
                (s, m) -> m.at = new Location(mock(World.class), 15, 64, 0),
                (s, m) -> s.forbidden = e -> e == m.entity);
        for (int i = 0; i < ways.size(); i++) {
            FakeShot shot = new FakeShot();
            FakeShot.Mob m = shot.target(15, 64, 0);
            shot.mob(5, 64, 2);
            DroneShot.Projectile p = fire(shot);
            steps(p, 6);
            ways.get(i).accept(shot, m);
            assertTrue(p.step(), "way " + i);
            assertTrue(shot.visuals.blasts.isEmpty(), "way " + i);
            assertTrue(shot.strikes.isEmpty(), "way " + i);
        }
    }

    @Test
    void aHarmlessBlastIsSeenAndHurtsNobody() {
        FakeShot shot = new FakeShot();
        shot.settings.set("homing_missile.blast-hurts", false);
        shot.target(10, 64, 0);
        fire(shot);
        shot.fly(100);
        assertEquals(1, shot.visuals.blasts.size());
        assertTrue(shot.strikes.isEmpty());
    }

    @Test
    void afterTheTimeLimitItExplodesWhereItIs() {
        FakeShot shot = new FakeShot();
        shot.settings.set("homing_missile.max-flight-ticks", 30);
        FakeShot.Mob m = shot.target(10, 64, 0);
        DroneShot.Projectile p = fire(shot);
        int ticks = 0;
        do {
            m.at.add(1.5, 0, 0); // faster than the missile
            ticks++;
        } while (!p.step());
        assertEquals(30, ticks);
        assertEquals(1, shot.visuals.blasts.size());
        assertTrue(shot.strikes.isEmpty(), "the target got away");
    }

    @Test
    void theOwnerArmourStandsSpectatorsAndDronesDontSetItOff() {
        FakeShot shot = new FakeShot();
        shot.target(14, 64, 0);
        shot.pilot.at(4, 64, 0);
        shot.world.add(shot.pilot.player);
        shot.world.add(Mocks.mob(ArmorStand.class, EntityType.ARMOR_STAND, 6, 64, 0, 20));
        Mocks.TestPlayer ghost = new Mocks.TestPlayer("Ghost", java.util.UUID.randomUUID()).at(8, 64, 0);
        ghost.gameMode = GameMode.SPECTATOR;
        shot.world.add(ghost.player);
        fire(shot);
        shot.fly(100);
        assertEquals(1, shot.visuals.blasts.size());
        assertTrue(shot.visuals.blasts.getFirst().at().getX() > 12, "it went past all of them");
    }

    @Test
    void anotherCreatureInTheWaySetsItOff() {
        FakeShot shot = new FakeShot();
        shot.target(20, 64, 0);
        shot.mob(8, 64, 0.5);
        fire(shot);
        shot.fly(100);
        assertEquals(1, shot.visuals.blasts.size());
        assertEquals(8, shot.visuals.blasts.getFirst().at().getX(), 1);
    }

    @Test
    void droneAndTargetAtTheSamePoint() {
        FakeShot shot = new FakeShot();
        FakeShot.Mob m = shot.target(0, 65 - 0.9, 0); // its middle is where the drone is
        assertEquals(1.8, m.entity.getHeight());
        fire(shot);
        shot.fly(2);
        assertEquals(1, shot.visuals.blasts.size());
        assertEquals(0, shot.visuals.blasts.getFirst().at().distance(shot.muzzle), 1e-6);
        assertEquals(1, shot.strikes.size());
    }

    @Test
    void sillyNumbersNeverBreakIt() {
        for (double silly : new double[] {Double.NaN, Double.NEGATIVE_INFINITY, -1, 0, 1e30}) {
            FakeShot shot = new FakeShot();
            for (String key : List.of("speed", "turn-degrees", "trigger-distance", "max-flight-ticks")) {
                shot.settings.set("homing_missile." + key, silly);
            }
            shot.target(9, 64, 3);
            fire(shot);
            for (Location at : shot.fly(1300)) {
                assertTrue(Double.isFinite(at.lengthSquared()), silly + ": " + at);
            }
        }
    }
}
