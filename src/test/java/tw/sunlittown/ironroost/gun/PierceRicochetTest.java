package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G07: bullets that go through entities ({@code shoot.projectile.pierce}) and glance off blocks
 * ({@code shoot.projectile.ricochet}), both for bullets that hit at once and for bullets that fly, through the same
 * hit path as any bullet.
 */
class PierceRicochetTest {

    @TempDir
    Path dir;

    static String gun(int speed, String projectile) {
        return """
                shoot:
                  mode: semi
                  projectile-speed: %d
                  projectile: {range: 100, trail: "", gravity: 0, drag: 1, %s}
                reload:
                  magazine: 50
                  ammo: none
                damage:
                  base: 8
                """.formatted(speed, projectile);
    }

    ShotWorld world() {
        return new ShotWorld(dir,
                new String[] {"pierce-fast.yml", gun(100, "pierce: {entities: 2, damage-multiplier: 0.5}")},
                new String[] {"pierce-slow.yml", gun(40, "pierce: {entities: 2, damage-multiplier: 0.5}")},
                new String[] {"bounce-fast.yml", gun(100, "ricochet: {max-bounces: 1, speed-multiplier: 0.8}")},
                new String[] {"bounce-slow.yml", gun(40, "ricochet: {max-bounces: 1, speed-multiplier: 0.8}")},
                new String[] {"plain.yml", gun(100, "size: 0.1")});
    }

    List<GunFiring.HitReport> hits(ShotWorld s, LivingEntity e) {
        return s.w.guns().firing().recentHits().stream().filter(h -> h.target() == e).toList();
    }

    void piercesTwoAndStopsAtTheThird(String gun, int ticks) {
        ShotWorld s = world();
        LivingEntity a = s.zombie(0, 64, 5), b = s.zombie(0, 64, 8), c = s.zombie(0, 64, 11), d = s.zombie(0, 64, 14);
        s.hold(gun);
        s.pull();
        s.ticks(ticks);
        assertEquals(1, hits(s, a).size());
        assertEquals(1, hits(s, b).size());
        assertEquals(1, hits(s, c).size(), "pierce.entities: 2 means through two, stopped by the third");
        assertTrue(hits(s, d).isEmpty());
        double first = hits(s, a).getFirst().damage();
        assertEquals(first * 0.5, hits(s, b).getFirst().damage(), 1e-9, "damage-multiplier after each one");
        assertEquals(first * 0.25, hits(s, c).getFirst().damage(), 1e-9);
        assertEquals(49, s.rounds(), "one round for the shot, however many it went through");
    }

    @Test
    void aPiercingBulletThatHitsAtOnceGoesThroughTwo() {
        piercesTwoAndStopsAtTheThird("pierce-fast", 0);
    }

    @Test
    void aPiercingBulletThatFliesGoesThroughTwo() {
        piercesTwoAndStopsAtTheThird("pierce-slow", 20);
    }

    @Test
    void aPlainBulletStopsAtTheFirst() {
        ShotWorld s = world();
        LivingEntity a = s.zombie(0, 64, 5), b = s.zombie(0, 64, 8);
        s.hold("plain");
        s.pull();
        assertEquals(1, hits(s, a).size());
        assertTrue(hits(s, b).isEmpty());
    }

    void glancesOffTheWall(String gun, int ticks) {
        ShotWorld s = world();
        s.w.port().walls.add(new BoundingBox(-5, 60, 6, 5, 70, 7)); // a wall ahead at z = 6
        LivingEntity behind = s.zombie(0, 64, -4); // behind the shooter
        s.hold(gun);
        s.pull();
        s.ticks(ticks);
        assertEquals(1, hits(s, behind).size(), "the bullet came back off the wall (past the shooter, never hitting her)");
    }

    @Test
    void aRicochetThatHitsAtOnceComesBackOffAWall() {
        glancesOffTheWall("bounce-fast", 0);
    }

    @Test
    void aRicochetThatFliesComesBackOffAWall() {
        glancesOffTheWall("bounce-slow", 20);
    }

    @Test
    void withoutRicochetTheWallStopsIt() {
        ShotWorld s = world();
        s.w.port().walls.add(new BoundingBox(-5, 60, 6, 5, 70, 7));
        LivingEntity behind = s.zombie(0, 64, -4);
        s.hold("plain");
        s.pull();
        assertTrue(hits(s, behind).isEmpty());
    }

    @Test
    void aRicochetLosesRangeEachTime() {
        ShotWorld s = world();
        s.w.port().walls.add(new BoundingBox(-5, 60, 50, 5, 70, 51)); // 50 blocks ahead
        LivingEntity behind = s.zombie(0, 64, -45); // the 100-block range leaves 50, 0.8 of it is 40: not enough
        s.hold("bounce-fast");
        s.pull();
        assertTrue(hits(s, behind).isEmpty(), "ricochet.speed-multiplier cuts the range left");
    }
}
