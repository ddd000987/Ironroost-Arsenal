package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.platform.Tracer;
import tw.sunlittown.turrets.testkit.FakeVisuals;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Shots are seen to start at the gun's muzzle, for the shooter and for the others, while they hit as before. */
class MuzzleTest {

    /** Shoots exactly where it points. */
    private static String gun(String shoot, String more) {
        return """
                shoot: {mode: semi, delay-between-shots: 0, %s}
                reload: {magazine: 50, ammo: none}
                damage: {base: 10}
                effects: {shoot: {muzzle: 1.0}}
                %s
                """.formatted(shoot, more);
    }

    private static final Muzzle.Hold HIP = new Muzzle.Hold(1, 1, false, false);

    @TempDir
    Path dir;
    private ShotWorld s;

    @AfterEach
    void stop() {
        if (s != null) {
            s.w.core.stop();
        }
    }

    private void world(String shoot) {
        s = new ShotWorld(dir, new String[] {"t.yml", gun(shoot, "")});
        s.hold("t");
    }

    private FakeVisuals visuals() {
        return s.w.platform.visuals;
    }

    private static void near(double x, double y, double z, Vector v) {
        assertTrue(v.distance(new Vector(x, y, z)) < 0.011, v + " is not " + new Vector(x, y, z));
    }

    // ------------------------------------------------------------------ where the muzzle is

    @Test
    void theMuzzleIsBesideTheEyesAndTurnsWithTheLook() {
        Location eye = new Location(Mocks.WORLD, 0, 0, 0, 0, 0); // along +z: right is -x
        near(-0.32, -0.53, 0.87, Muzzle.others(eye, 1, HIP));
        near(0.32, -0.53, 0.87, Muzzle.others(eye, 1, new Muzzle.Hold(-1, 1, false, false)));
        near(-0.5, -0.33, 1.31, Muzzle.own(eye, 1, HIP));
        near(-0.25, -0.165, 1.31, Muzzle.own(eye, 1, new Muzzle.Hold(1, 2, false, false))); // the gun isn't magnified
        near(0, -0.12, 1.31, Muzzle.own(eye, 1, new Muzzle.Hold(1, 1, true, false)));
        near(-0.04, -0.16, 0.94, Muzzle.others(eye, 1, new Muzzle.Hold(1, 1, false, true)));
        near(-0.87, -0.53, -0.32, Muzzle.others(new Location(Mocks.WORLD, 0, 0, 0, 90, 0), 1, HIP)); // along -x
        // measured on the bundled rifle's model, looking 45 degrees up and down
        near(-0.32, 0.21, 0.82, Muzzle.others(new Location(Mocks.WORLD, 0, 0, 0, 0, -45), 1.09, HIP));
        near(-0.32, -1.15, 0.54, Muzzle.others(new Location(Mocks.WORLD, 0, 0, 0, 0, 45), 1.09, HIP));
    }

    // ------------------------------------------------------------------ tracers

    @Test
    void theShooterAndTheOthersSeeTheTracerLeaveTheirMuzzleAndReachTheHit() {
        world("projectile-speed: 100, projectile: {range: 100}");
        Mocks.TestPlayer bob = s.w.join("Bob");
        Mocks.TestPlayer far = s.w.join("Far");
        bob.location = new Location(Mocks.WORLD, 5, 64, 3);
        far.location = new Location(Mocks.WORLD, 80, 64, 3);
        LivingEntity zombie = s.zombie(0, 64, 20.35); // its front, less the bullet's half width, is at z = 20
        s.pull();

        assertEquals(1, s.hits().size());
        assertTrue(s.w.guns().firing().recentHits().stream().anyMatch(h -> h.target() == zombie
                && Math.abs(h.distance() - 20) < 0.01), "measured from the eyes, as ever");
        List<FakeVisuals.Shot> own = visuals().tracers(s.ann.id);
        List<FakeVisuals.Shot> others = visuals().tracers(bob.id);
        assertEquals(Tracer.DOTS, own.size());
        assertEquals(Tracer.DOTS, others.size());
        assertTrue(visuals().tracers(far.id).isEmpty());
        near(-0.5, 65.29, 1.31, own.getFirst().from().toVector());
        near(-0.32, 65.09, 0.87, others.getFirst().from().toVector());
        near(0, 65.62, 20, own.getLast().to().toVector());
        near(0, 65.62, 20, others.getLast().to().toVector());
        assertEquals(4, own.getFirst().ticks());
        assertEquals("tracer FFE08A", own.getFirst().particle());
    }

    @Test
    void aWallAtTheMuzzleMakesTheLineStartAtTheEyes() {
        world("projectile-speed: 100, projectile: {range: 100}");
        s.w.port().walls.add(new BoundingBox(-3, 60, 0.9, -0.2, 70, 4)); // a corner to the right: the eyes look past it
        s.pull();
        near(0, 65.47, 0, visuals().tracers(s.ann.id).getFirst().from().toVector());
    }

    @Test
    void aWallAheadIsNoWallAtTheMuzzle() {
        world("projectile-speed: 100, projectile: {range: 100}");
        s.w.port().walls.add(new BoundingBox(-5, 60, 3, 5, 70, 4));
        s.pull();
        List<FakeVisuals.Shot> own = visuals().tracers(s.ann.id);
        assertEquals(1, own.size(), "a short line is one dot");
        near(-0.5, 65.29, 1.31, own.getFirst().from().toVector());
        near(0, 65.62, 3, own.getFirst().to().toVector());
    }

    @Test
    void whatIsHitBeforeTheMuzzleDrawsNothing() {
        world("projectile-speed: 100, projectile: {range: 100}");
        s.zombie(0, 64, 1.1);
        s.pull();
        assertEquals(1, s.hits().size());
        assertTrue(visuals().tracers(s.ann.id).isEmpty());
    }

    @Test
    void aPiercingBulletIsOneLineAndARicochetFliesOnFromTheWall() {
        world("projectile-speed: 100, projectile: {range: 40, pierce: {entities: 1}, ricochet: {max-bounces: 1}}");
        s.zombie(0, 64, 5);
        s.w.port().walls.add(new BoundingBox(-5, 60, 12, 5, 70, 13));
        s.pull();
        List<FakeVisuals.Shot> first = visuals().tracers(s.ann.id);
        assertEquals(Tracer.DOTS, first.size(), "one line up to the wall");
        near(0, 65.62, 12, first.getLast().to().toVector());
        s.ticks(first.getFirst().ticks());
        List<FakeVisuals.Shot> all = visuals().tracers(s.ann.id);
        assertEquals(2 * Tracer.DOTS, all.size());
        near(0, 65.62, 11.99, all.get(Tracer.DOTS).from().toVector());
        assertTrue(all.getLast().to().getZ() < 5, "back where it came from");
        s.ticks(20);
        assertEquals(all.size(), visuals().tracers(s.ann.id).size());
    }

    @Test
    void everyBounceWaitsForTheTracerToGetThere() {
        world("projectile-speed: 100, projectile: {range: 60, ricochet: {max-bounces: 2, speed-multiplier: 1}}");
        s.w.port().walls.add(new BoundingBox(-5, 60, 12, 5, 70, 13));
        s.w.port().walls.add(new BoundingBox(-5, 60, -13, 5, 70, -12));
        s.pull();
        List<Integer> seen = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            seen.add(visuals().tracers(s.ann.id).size() / Tracer.DOTS);
            s.tick();
        }
        assertEquals(List.of(1, 2, 3), seen.stream().distinct().toList(), "one after the other: " + seen);
    }

    @Test
    void aFlyingBulletIsDrawnBackOntoItsPath() {
        world("projectile-speed: 50, projectile: {range: 100, gravity: 0, drag: 1}");
        s.pull();
        s.ticks(6);
        List<FakeVisuals.Shot> own = visuals().tracers(s.ann.id);
        near(-0.5, 65.29, 1.31, own.getFirst().from().toVector());
        IntStream.range(1, own.size()).forEach(i -> assertEquals(own.get(i - 1).to(), own.get(i).from()));
        assertEquals(0, own.getLast().to().getX(), 1e-9);
        assertEquals(65.62, own.getLast().to().getY(), 1e-9);
    }

    @Test
    void aShotgunShowsOneDotAPellet() {
        s = new ShotWorld(dir);
        s.hold("shotgun");
        s.pull();
        assertEquals(s.w.type("shotgun").shoot().fire().projectilesPerShot(), visuals().tracers(s.ann.id).size());
    }

    @Test
    void anotherParticleIsDrawnAlongTheSameLine() {
        world("projectile-speed: 100, projectile: {range: 10, trail: crit}");
        s.pull();
        assertTrue(visuals().tracers(s.ann.id).isEmpty());
        List<FakeVisuals.Shot> dots = visuals().shots.stream().filter(d -> d.particle().equals("CRIT")).toList();
        assertEquals(9, dots.size());
        near(0, 65.62, 10, dots.getLast().from().toVector());
    }

    @Test
    void aTracerCanHaveAnotherColor() {
        assertEquals(0x112233, Tracer.color("tracer #112233"));
        assertEquals(0x112233, Tracer.color("Tracer 112233"));
        assertEquals(Tracer.COLOR, Tracer.color("tracer"));
        assertEquals(-1, Tracer.color("tracer red"));
        assertEquals(-1, Tracer.color("crit"));
        world("projectile-speed: 100, projectile: {range: 10, trail: \"tracer red\"}");
        s.pull();
        assertEquals("tracer FFE08A", visuals().tracers(s.ann.id).getFirst().particle());
    }

    // ------------------------------------------------------------------ rockets

    @Test
    void aRocketLeavesTheMuzzleAndLandsWhereItReallyDoes() {
        s = new ShotWorld(dir, new String[] {"t.yml", gun("projectile-speed: 50, projectile: {range: 100, gravity: 0, "
                + "drag: 1, look: item, look-item: lightning_rod}",
                "explosion: {shape: sphere, radius: 3, damage: 5, detonation: {on-block: true, delay-ticks: 1}}")});
        s.hold("t");
        s.w.join("Bob").location = new Location(Mocks.WORLD, 5, 64, 3);
        s.w.port().walls.add(new BoundingBox(-5, 60, 15, 5, 70, 16));
        s.pull();
        s.ticks(10);
        List<Vector> way = s.w.port().bulletWay;
        near(-0.41, 65.19, 1.09, way.getFirst()); // midway between what the shooter and the others see
        assertTrue(way.get(1).getX() < 0 && way.get(1).getX() > way.getFirst().getX());
        assertEquals(0, way.getLast().getX(), 1e-9);
        assertEquals(65.62, way.getLast().getY(), 1e-9);
        assertEquals(15, way.getLast().getZ(), 0.1);
        assertEquals(1, s.w.guns().explosions().recent().size());
    }

    // ------------------------------------------------------------------ the light of a shot

    @Test
    void aShotLightsUpItsMuzzleAsBrightAsTheFileSays() {
        s = new ShotWorld(dir, new String[] {"t.yml", gun("projectile: {range: 100}", "").replace("muzzle: 1.0", "muzzle: 1.0, light: 9")});
        s.hold("t");
        s.pull();
        assertEquals(1, visuals().lights.size());
        FakeVisuals.Flash light = visuals().lights.getFirst();
        assertEquals(9, light.size());
        assertEquals(s.ann.id, light.unit());
        near(-0.5, 65.29, 1.31, light.at().toVector());
        assertTrue(visuals().flashes.isEmpty(), "no big fire before the sights");
    }

    @Test
    void biggerGunsAreBrighter() throws Exception {
        int before = 0;
        for (List<String> size : List.of(List.of("pistol", "smg"), List.of("rifle"), List.of("lmg", "revolver", "marksman-rifle"),
                List.of("shotgun"), List.of("sniper"), List.of("rocket-launcher"))) {
            int light = 0;
            for (String gun : size) {
                light = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                        Path.of("src/main/resources/guns", gun + ".yml").toFile()).getInt("effects.shoot.light");
                assertTrue(light > before && light <= 15, gun + ": " + light);
            }
            before = light;
        }
        before = 0;
        for (String unit : List.of("drones/machine_gun", "weapons/machine_gun", "weapons/rapid", "weapons/mortar", "weapons/siege")) {
            var fx = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    Path.of("src/main/resources", unit + ".yml").toFile()).getConfigurationSection("effects");
            assertTrue(fx.getInt("muzzle-light") > before && fx.getInt("muzzle-light") <= 15, unit);
            before = fx.getInt("muzzle-light");
        }
        // a drone is half a block wide: its fire is smaller than a turret's of the same caliber
        for (List<String> units : List.of(List.of("drones/machine_gun", "weapons/faf_missile", "weapons/mortar"),
                List.of("weapons/machine_gun", "weapons/rapid", "weapons/siege"))) {
            double flash = 0;
            for (String unit : units) {
                double size = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                        Path.of("src/main/resources", unit + ".yml").toFile()).getDouble("effects.muzzle-flash");
                assertTrue(size > flash, unit);
                flash = size;
            }
        }
    }
}
