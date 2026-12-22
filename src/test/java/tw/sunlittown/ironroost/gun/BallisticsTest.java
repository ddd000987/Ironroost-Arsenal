package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.projectile.Bullet;
import tw.sunlittown.ironroost.gun.projectile.BulletFlights;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** G02: bullets that hit at once and bullets that fly (WeaponMechanics' AProjectile), walls and the bullet limit. */
class BallisticsTest {

    @TempDir
    Path dir;

    static ProjectileSpec spec(double speed, double gravity, double drag, double range, int maxTicks) {
        return new ProjectileSpec(speed, gravity, drag, 0.1, range, maxTicks, "", ProjectileSpec.Look.NONE, "");
    }

    @Test
    void fastBulletsHitAtOnceAndSlowOnesFly() {
        assertTrue(spec(60, 0, 1, 100, 600).hitscan());
        assertTrue(spec(80, 9.8, 0.99, 100, 600).hitscan());
        assertFalse(spec(59.9, 0, 1, 100, 600).hitscan());
        assertEquals(4.0, spec(80, 0, 1, 100, 600).speedPerTick(), 1e-12, "blocks a second / 20");
        assertEquals(0.049, spec(80, 9.8, 1, 100, 600).gravityPerTick(), 1e-12, "WeaponMechanics divides gravity by 200");
    }

    @Test
    void aFlyingBulletFollowsWeaponMechanicsStepsExactly() {
        ProjectileSpec s = spec(20, 9.8, 0.99, 500, 600);
        Bullet<String> b = new Bullet<>(1, Mocks.WORLD, null, new Vector(0, 100, 0), new Vector(0, 0, 1), s, "shot");
        // the same loop written out: gravity, then drag, then move
        Vector pos = new Vector(0, 100, 0);
        Vector motion = new Vector(0, 0, 1).multiply(1.0);
        double travelled = 0;
        for (int t = 0; t < 30; t++) {
            motion.setY(motion.getY() - 9.8 / 200);
            motion.multiply(0.99);
            Bullet.Step step = b.tick(BulletWorld.EMPTY);
            travelled += motion.length();
            pos.add(motion);
            assertNull(step.hit());
            assertFalse(step.over());
            SpreadTest.assertVector(pos, b.position(), "tick " + t);
        }
        assertEquals(travelled, b.travelled(), 1e-9);
        assertTrue(b.position().getY() < 100 - 3, "it drops: " + b.position());
    }

    @Test
    void withoutGravityOrDragItFliesStraightAtOneSpeed() {
        Bullet<String> b = new Bullet<>(1, Mocks.WORLD, null, new Vector(), new Vector(1, 0, 0), spec(40, 0, 1, 100, 600), "");
        for (int t = 0; t < 5; t++) {
            b.tick(BulletWorld.EMPTY);
        }
        SpreadTest.assertVector(new Vector(10, 0, 0), b.position(), "2 blocks a tick");
    }

    @Test
    void itStopsAtItsRangeAndItsTime() {
        Bullet<String> b = new Bullet<>(1, Mocks.WORLD, null, new Vector(), new Vector(1, 0, 0), spec(40, 0, 1, 7, 600), "");
        Bullet.Step last = null;
        int ticks = 0;
        do {
            last = b.tick(BulletWorld.EMPTY);
            ticks++;
        } while (!last.over() && ticks < 100);
        assertEquals(4, ticks, "2 + 2 + 2 + the last 1 block");
        assertEquals(7, b.travelled(), 1e-9, "not a hair past its range");
        Bullet<String> c = new Bullet<>(2, Mocks.WORLD, null, new Vector(), new Vector(1, 0, 0), spec(20, 0, 1, 500, 3), "");
        c.tick(BulletWorld.EMPTY);
        c.tick(BulletWorld.EMPTY);
        assertTrue(c.tick(BulletWorld.EMPTY).over(), "3 ticks at most");
    }

    @Test
    void itStopsAtTheWallItMeetsMidTick() {
        BoundingBox wall = new BoundingBox(5.5, -10, -10, 6.5, 10, 10);
        BulletWorld world = (w, from, dir, dist, size, ignore) -> {
            var r = tw.sunlittown.ironroost.testkit.Rays.trace(wall, from, dir, dist);
            return r == null ? null : BulletHit.block(r.getHitPosition(), r.getHitPosition().distance(from), "STONE");
        };
        Bullet<String> b = new Bullet<>(1, Mocks.WORLD, null, new Vector(), new Vector(1, 0, 0), spec(40, 0, 1, 100, 600), "");
        b.tick(world);
        b.tick(world);
        Bullet.Step hit = b.tick(world);
        assertTrue(hit.over());
        assertNotNull(hit.hit());
        assertEquals(5.5, b.position().getX(), 1e-9, "at the wall's face");
        assertEquals(5.5, b.travelled(), 1e-9);
    }

    @Test
    void atMostTheLimitFliesMoreWaitAndTheRestAreNotFired() {
        BulletFlights<String> f = new BulletFlights<>(2);
        List<String> launched = new ArrayList<>();
        BulletFlights.Events<String> ev = new BulletFlights.Events<>() {
            public void launched(Bullet<String> b) { launched.add(b.shot()); }
            public void hit(Bullet<String> b, BulletHit hit, double distance) { }
        };
        ProjectileSpec s = spec(20, 0, 1, 2, 600);
        for (int i = 1; i <= 5; i++) {
            boolean ok = f.launch(new Bullet<>(i, Mocks.WORLD, null, new Vector(), new Vector(1, 0, 0), s, "b" + i), ev);
            assertEquals(i <= 4, ok, "bullet " + i);
        }
        assertEquals(2, f.flying());
        assertEquals(2, f.waiting());
        assertEquals(List.of("b1", "b2"), launched);
        f.tick(BulletWorld.EMPTY, ev);
        assertEquals(List.of("b1", "b2"), launched, "still flying (range 2 at 1 a tick)");
        f.tick(BulletWorld.EMPTY, ev);
        assertEquals(List.of("b1", "b2", "b3", "b4"), launched, "the waiting ones fly once there is room");
        assertEquals(0, f.waiting());
    }

    @Test
    void aShooterRemovedWhileTheirBulletsMoveDoesNotStopTheOthers() {
        BulletFlights<String> f = new BulletFlights<>(5);
        java.util.UUID kicked = java.util.UUID.randomUUID();
        List<String> moved = new ArrayList<>();
        List<String> gone = new ArrayList<>();
        BulletFlights.Events<String> ev = new BulletFlights.Events<>() {
            public void moved(Bullet<String> b, Bullet.Step step) {
                moved.add(b.shot());
                if (b.shot().equals("a1")) {
                    f.removeShooter(kicked, this); // as a kick in the middle of the tick does
                }
            }
            public void hit(Bullet<String> b, BulletHit hit, double distance) { }
            public void gone(Bullet<String> b) { gone.add(b.shot()); }
        };
        ProjectileSpec s = spec(20, 0, 1, 1, 600);
        java.util.UUID other = java.util.UUID.randomUUID();
        f.launch(new Bullet<>(1, Mocks.WORLD, kicked, new Vector(), new Vector(1, 0, 0), s, "a1"), ev);
        f.launch(new Bullet<>(2, Mocks.WORLD, kicked, new Vector(), new Vector(1, 0, 0), s, "a2"), ev);
        f.launch(new Bullet<>(3, Mocks.WORLD, other, new Vector(), new Vector(1, 0, 0), s, "b1"), ev);
        f.tick(BulletWorld.EMPTY, ev);
        assertEquals(List.of("a1", "b1"), moved);
        assertEquals(List.of("a1", "a2"), gone.stream().filter(g -> g.startsWith("a")).toList(), "each reported gone once");
    }

    @Test
    void theLimitInConfigIsUsed() {
        ShotWorld s = new ShotWorld(dir);
        assertEquals(200, s.w.guns().firing().flights().max());
    }

    @Test
    void aHitscanBulletDoesNotGoThroughWalls() {
        ShotWorld s = new ShotWorld(dir);
        LivingEntity zombie = s.zombie(0, 64.5, 10);
        s.w.port().walls.add(new BoundingBox(-2, 60, 5, 2, 70, 6));
        s.hold("aim");
        s.pull();
        assertEquals(49, s.rounds(), "the shot was fired");
        assertTrue(s.hits().isEmpty(), "the zombie behind the wall isn't hit");
        s.w.port().walls.clear();
        s.tick();
        s.pull();
        assertEquals(1, s.hits().size());
        assertSame(zombie, s.hits().getFirst().target());
    }

    @Test
    void aSlowBulletFliesTicksBeforeItHitsAndIsShownWhileItFlies() {
        ShotWorld s = new ShotWorld(dir, new String[] {"crossbow.yml", """
                shoot:
                  mode: semi
                  projectile-speed: 20
                  projectile:
                    gravity: 0
                    drag: 1
                    look: item
                    look-item: arrow
                    trail: ""
                reload:
                  magazine: 5
                  ammo: none
                damage:
                  base: 4
                """});
        LivingEntity zombie = s.zombie(0, 64.5, 6);
        s.hold("crossbow");
        s.pull();
        assertTrue(s.hits().isEmpty(), "not at once");
        assertEquals(1, s.w.guns().firing().flights().flying());
        s.ticks(4);
        assertTrue(s.hits().isEmpty(), "1 block a tick, 5.7 blocks away");
        s.ticks(3);
        assertEquals(1, s.hits().size());
        assertSame(zombie, s.hits().getFirst().target());
        assertEquals(0, s.w.guns().firing().flights().flying());
        List<String> ev = s.w.port().bulletEvents;
        assertTrue(ev.getFirst().startsWith("show ") && ev.getFirst().endsWith(" arrow"), ev.toString());
        assertTrue(ev.contains("hide " + ev.getFirst().split(" ")[1]), ev.toString());
        assertTrue(ev.stream().filter(e -> e.startsWith("move")).count() >= 5, ev.toString());
    }

    @Test
    void stoppingThePluginRemovesTheBulletsInTheAir() {
        ShotWorld s = new ShotWorld(dir, new String[] {"slow.yml", """
                shoot:
                  mode: semi
                  projectile-speed: 10
                  projectile: {look: item}
                reload:
                  ammo: none
                """});
        s.hold("slow");
        s.pull();
        assertEquals(1, s.w.guns().firing().flights().flying());
        s.w.core.stop();
        assertEquals(0, s.w.guns().firing().flights().flying());
        assertTrue(s.w.port().bulletEvents.getLast().startsWith("hide "));
    }

    @Test
    void switchingGunsOffRemovesTheBulletsInTheAir() throws Exception {
        ShotWorld s = new ShotWorld(dir, new String[] {"slow.yml", """
                shoot:
                  mode: semi
                  projectile-speed: 10
                  projectile: {look: item}
                reload:
                  ammo: none
                """});
        s.hold("slow");
        s.pull();
        assertEquals(1, s.w.guns().firing().flights().flying());
        java.nio.file.Path config = dir.resolve("config.yml");
        String text = java.nio.file.Files.readString(config);
        String on = "switched back on)\n  enabled: true";
        assertTrue(text.contains(on), "the guns: section's switch");
        java.nio.file.Files.writeString(config, text.replace(on, "switched back on)\n  enabled: false"));
        s.w.core.turrets().reload();
        assertFalse(s.w.guns().settings().enabled());
        assertEquals(0, s.w.guns().firing().flights().flying(), "no bullet hangs in the air while guns are off");
        assertTrue(s.w.port().bulletEvents.getLast().startsWith("hide "));
    }
}
