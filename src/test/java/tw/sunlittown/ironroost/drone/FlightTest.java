package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.drone.Flight.Course;
import tw.sunlittown.ironroost.drone.Flight.Settings;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Where a drone flies: beside its owner, around its target, and never into a mistake in its settings. */
class FlightTest {

    private static Location at(double x, double y, double z, float yaw) {
        return new Location(Mocks.WORLD, x, y, z, yaw, 0);
    }

    private static Settings read(String yaml, List<String> problems) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(yaml);
        } catch (InvalidConfigurationException e) {
            throw new IllegalStateException(e);
        }
        return Settings.read(y.getConfigurationSection("flight"), problems, "drones/test.yml");
    }

    private static double sideways(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** True if the drone's head is within the owner's body. */
    private static boolean inside(Location drone, Location owner) {
        double up = drone.getY() - owner.getY();
        return up > -0.9 && up < 1.4 && sideways(drone, owner) < 0.6;
    }

    private static void finite(Location l) {
        assertTrue(Double.isFinite(l.lengthSquared()) && Float.isFinite(l.getYaw()) && Float.isFinite(l.getPitch()), l.toString());
    }

    // ------------------------------------------------------------------ settings

    @Test
    void aMissingSectionOrKeyMeansTheDefault() {
        List<String> problems = new ArrayList<>();
        assertEquals(Settings.DEFAULTS, Settings.read(null, problems, "drones/test.yml"));
        assertEquals(Settings.DEFAULTS, read("id: x", problems));
        assertEquals(Settings.DEFAULTS, read("flight: {}", problems));
        Settings s = read("flight: {side: -2, pursue: {distance: 9}}", problems);
        assertEquals(-2, s.side());
        assertEquals(9, s.pursuit().distance());
        assertEquals(Settings.DEFAULTS.height(), s.height());
        assertEquals(Settings.DEFAULTS.pursuit().speed(), s.pursuit().speed());
        assertEquals(List.of(), problems);
    }

    @Test
    void aValueThatCantBeUsedIsReportedAndReplaced() {
        for (String key : List.of("side", "behind", "height", "hover-height", "smoothing", "catch-up-speed", "pursue.distance",
                "pursue.height", "pursue.speed", "pursue.circle-speed")) {
            for (String bad : List.of(".nan", ".inf", "-.inf", "1e9", "-1e9", "fast", "[1, 2]")) {
                List<String> problems = new ArrayList<>();
                String[] path = key.split("\\.");
                String yaml = path.length == 1 ? "flight: {" + key + ": " + bad + "}"
                        : "flight: {" + path[0] + ": {" + path[1] + ": " + bad + "}}";
                assertEquals(Settings.DEFAULTS, read(yaml, problems), yaml);
                assertEquals(1, problems.size(), yaml + " " + problems);
                assertTrue(problems.getFirst().startsWith("drones/test.yml flight." + key + ": '"), problems.getFirst());
            }
        }
        List<String> problems = new ArrayList<>();
        assertEquals(Settings.DEFAULTS, read("flight: {smoothing: -1, height: -3, pursue: {speed: 0}}", problems));
        assertEquals(3, problems.size());
    }

    @Test
    void aPlaceInsideTheOwnerIsRefused() {
        List<String> problems = new ArrayList<>();
        assertEquals(Settings.DEFAULTS, read("flight: {side: 0, behind: 0}", problems));
        assertEquals(1, problems.size());
        problems.clear();
        assertEquals(0, read("flight: {side: 0, behind: 0, height: 2}", problems).side(), "above their head is fine");
        assertEquals(List.of(), problems);
    }

    // ------------------------------------------------------------------ appearing and following

    @Test
    void itAppearsAndStaysBesideItsOwnerWhereverTheyLook() {
        for (int yaw = -360; yaw <= 360; yaw += 15) {
            Location owner = at(100.5, 70, -20.5, yaw);
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS);
            assertEquals(at(100.5, 70, -20.5, yaw), owner, "the owner's place isn't changed");
            finite(drone);
            assertFalse(inside(drone, owner), "yaw " + yaw);
            assertTrue(drone.distance(owner) < 3);
            // out of their view: not in front of them
            double ahead = owner.getDirection().dot(drone.toVector().subtract(owner.toVector()).setY(0));
            assertTrue(ahead <= 0, "yaw " + yaw + ": " + ahead);
            // and on their right
            Location look = at(0, 0, 0, yaw + 90);
            assertTrue(look.getDirection().dot(drone.toVector().subtract(owner.toVector()).setY(0)) > 0.7, "yaw " + yaw);
            Location next = Flight.follow(drone, owner, true, Settings.DEFAULTS, new Course());
            assertEquals(0, next.distance(drone), 0.02, "it is there already");
            assertEquals(owner.getYaw(), next.getYaw());
        }
    }

    @Test
    void aStationaryDroneHoversAboveThePlace() {
        Location owner = at(5, 64, 5, 30);
        Location drone = Flight.spawnPoint(owner, true, Settings.DEFAULTS);
        assertEquals(0, sideways(drone, owner), 1e-9);
        assertTrue(drone.getY() > owner.getY() + 1.5);
    }

    @Test
    void itRestsBesideAnOwnerWhoStandsStill() {
        Location owner = at(0, 64, 0, 0);
        Location drone = at(12, 70, 3, 0);
        Course course = new Course();
        for (int i = 0; i < 60; i++) {
            drone = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
        }
        assertEquals(drone, Flight.follow(drone, owner, true, Settings.DEFAULTS, course), "it doesn't creep on for ever");
        assertEquals(0, drone.distance(Flight.spawnPoint(owner, false, Settings.DEFAULTS)), 0.02);
    }

    @Test
    void itKeepsUpWithAnOwnerWhoSprintsJumpsAndFalls() {
        // blocks a tick: sprinting and jumping, the fastest horse, a rocket with an elytra, falling as fast as one can
        double[][] speeds = {{0.28, 0}, {0.36, 0}, {0.75, 0}, {2.5, 0}, {0, -3.9}};
        double[] most = {3, 3, 4, 6, 6};
        for (int k = 0; k < speeds.length; k++) {
            for (int yaw = 0; yaw < 360; yaw += 45) {
                Location owner = at(0, 200, 0, yaw);
                Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS);
                Course course = new Course();
                for (int i = 0; i < 40; i++) {
                    owner.add(owner.getDirection().multiply(speeds[k][0])).add(0, speeds[k][1], 0);
                    drone = Flight.follow(drone, owner, false, Settings.DEFAULTS, course);
                    finite(drone);
                    assertFalse(inside(drone, owner));
                    assertTrue(drone.distance(owner) < most[k], "speed " + speeds[k][0] + "/" + speeds[k][1] + ": " + drone.distance(owner));
                }
            }
        }
    }

    /** The owner's feet above the ground in each tick of an ordinary jump. */
    private static final double[] JUMP = {0.42, 0.7532, 1.0013, 1.1661, 1.2492, 1.2522, 1.1768, 1.0244, 0.7967, 0.4952, 0.1213, 0};

    @Test
    void itFliesOnLevelWhileItsOwnerRunsAndJumps() {
        Location owner = at(0, 64, 0, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS);
        Course course = new Course();
        double height = drone.getY();
        drone = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
        for (int i = 0; i < 10 * JUMP.length; i++) {
            double up = JUMP[i % JUMP.length];
            owner.add(0, 0, 0.33).setY(64 + up);
            drone = Flight.follow(drone, owner, up == 0, Settings.DEFAULTS, course);
            assertEquals(height, drone.getY(), 1e-9, "tick " + i);
            assertTrue(sideways(drone, owner) < 3, "it still keeps up");
            assertFalse(inside(drone, owner));
        }
    }

    @Test
    void itTakesAStepGently() {
        for (double step : new double[]{0.5, 1, -1}) {
            Location owner = at(0, 64, 0, 0);
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS);
            Course course = new Course();
            double start = drone.getY();
            drone = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
            owner.setY(64 + step);
            for (int i = 0; i < 40; i++) {
                double before = drone.getY();
                drone = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
                assertTrue(Math.abs(drone.getY() - before) < 0.25, "step " + step + ", tick " + i);
                assertTrue((drone.getY() - before) * step >= 0, "straight there, not to and fro");
            }
            assertEquals(start + step, drone.getY(), 0.03);
        }
    }

    @Test
    void itGoesAlongWithAnOwnerWhoReallyFliesAndStopsThere() {
        Location owner = at(0, 64, 0, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS);
        Course course = new Course();
        drone = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
        for (int i = 0; i < 60; i++) {
            owner.add(0, 0.375, 0); // straight up, as in creative mode
            drone = Flight.follow(drone, owner, false, Settings.DEFAULTS, course);
            assertTrue(drone.distance(owner) < 3, "tick " + i + ": " + drone.distance(owner));
        }
        owner.add(0, 0.9, 0);
        for (int i = 0; i < 60; i++) {
            drone = Flight.follow(drone, owner, false, Settings.DEFAULTS, course);
        }
        assertEquals(owner.getY() + Settings.DEFAULTS.height(), drone.getY(), 0.03, "level with an owner who hovers");
    }

    @Test
    void itGoesAroundAnOwnerWhoTurnsOrStandsInItsWay() {
        for (int turn = -180; turn <= 180; turn += 20) {
            Location owner = at(0, 64, 0, 0);
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS);
            Course course = new Course();
            drone = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
            owner.setYaw(turn);
            for (int i = 0; i < 60; i++) {
                drone = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
                assertFalse(inside(drone, owner), "turn " + turn + ", tick " + i + ": " + drone);
            }
            assertEquals(0, drone.distance(Flight.spawnPoint(owner, false, Settings.DEFAULTS)), 0.1, "turn " + turn);
        }
        // coming back from every side, also straight through them
        for (int side = 0; side < 360; side += 5) {
            Location owner = at(0, 64, 0, 0);
            Location spot = Flight.spawnPoint(owner, false, Settings.DEFAULTS);
            double a = Math.atan2(spot.getZ(), spot.getX()) + Math.toRadians(side);
            Location drone = at(Math.cos(a) * 9, 65, Math.sin(a) * 9, 0);
            Course course = new Course();
            for (int i = 0; i < 60; i++) {
                Location next = Flight.follow(drone, owner, true, Settings.DEFAULTS, course);
                assertFalse(inside(next, owner), "from " + side + ": " + next);
                assertTrue(next.distance(drone) < 1.5, "it flies back, it doesn't jump");
                drone = next;
            }
            assertEquals(0, drone.distance(spot), 0.1, "from " + side);
        }
    }

    // ------------------------------------------------------------------ pursuing

    private static Zombie moving(Location[] where) {
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 0, 0, 20);
        when(z.getLocation()).thenAnswer(i -> where[0].clone());
        return z;
    }

    @Test
    void itCirclesAroundATargetThatRuns() {
        Location[] where = {at(20, 64, 0, 0)};
        Zombie z = moving(where);
        Location drone = at(0, 65, 0, 0);
        Course course = new Course();
        double turned = 0;
        for (int i = 0; i < 300; i++) {
            if (i < 100) {
                where[0].add(0.2, 0, 0.2);
            }
            Location next = Flight.pursue(drone, z, Settings.DEFAULTS, course, (a, b) -> true);
            finite(next);
            assertTrue(next.distance(drone) > 0.05 && next.distance(drone) < 1.5, "it keeps moving and never jumps");
            if (i > 100) {
                assertTrue(sideways(next, where[0]) < 7 && sideways(next, where[0]) > 3, "near it: " + sideways(next, where[0]));
                turned += Math.IEEEremainder(Math.atan2(next.getZ() - where[0].getZ(), next.getX() - where[0].getX())
                        - Math.atan2(drone.getZ() - where[0].getZ(), drone.getX() - where[0].getX()), 2 * Math.PI);
            }
            drone = next;
        }
        assertTrue(Math.abs(turned) > 2 * Math.PI, "all the way around");
    }

    /** A wall at x = 10 of this height, as far as one can see. */
    private static Flight.PathCheck wall(double top) {
        return (a, b) -> {
            if ((a.getX() < 10) == (b.getX() < 10)) {
                return true;
            }
            double share = (10 - a.getX()) / (b.getX() - a.getX());
            return a.getY() + share * (b.getY() - a.getY()) > top;
        };
    }

    @Test
    void itNeverCrossesAWallAndWaitsUntilTheWayIsClear() {
        Location[] where = {at(20, 64, 0, 0)};
        Zombie z = moving(where);
        Location drone = at(0, 65, 0, 0);
        Course course = new Course();
        for (int i = 0; i < 200; i++) {
            Location next = Flight.pursue(drone, z, Settings.DEFAULTS, course, wall(500));
            assertTrue(next.getX() < 10, "it stays on its side");
            assertTrue(next.getY() < 80, "and doesn't climb for ever");
            drone = next;
        }
        assertEquals(drone, Flight.pursue(drone, z, Settings.DEFAULTS, course, wall(500)), "it waits");
        for (int i = 0; i < 100; i++) {
            drone = Flight.pursue(drone, z, Settings.DEFAULTS, course, (a, b) -> true);
        }
        assertTrue(sideways(drone, where[0]) < 7, "the wall is gone: on it goes");
    }

    @Test
    void itFliesOverALowWallWithItsHeadClear() {
        Location[] where = {at(20, 64, 0, 0)};
        Zombie z = moving(where);
        Location drone = at(0, 65, 0, 0);
        Course course = new Course();
        for (int i = 0; i < 200; i++) {
            Location next = Flight.pursue(drone, z, Settings.DEFAULTS, course, wall(69));
            assertTrue(wall(69).clear(drone, next), "over it, not through it");
            drone = next;
        }
        assertTrue(sideways(drone, where[0]) < 7, "it got there");

        // a ceiling just above its place stops the drone's head, though not its position
        Location low = at(0, 65, 0, 0);
        Flight.PathCheck ceiling = (a, b) -> Math.max(a.getY(), b.getY()) < 66.5;
        for (int i = 0; i < 50; i++) {
            low = Flight.pursue(low, z, Settings.DEFAULTS, course, ceiling);
            assertTrue(low.getY() + 0.9 < 66.5);
        }
    }

    @Test
    void theSamePointAnotherWorldAndGivenLocations() {
        Location here = at(1, 2, 3, 40);
        Location there = new Location(mock(World.class), 1, 2, 3);
        Location[] where = {here};
        Zombie z = moving(where);
        Location drone = here.clone();
        Course course = new Course();
        for (int i = 0; i < 20; i++) {
            drone = Flight.pursue(drone, z, Settings.DEFAULTS, course, (a, b) -> true);
            finite(drone);
        }
        drone = here.clone();
        course = new Course();
        for (int i = 0; i < 20; i++) {
            drone = Flight.follow(drone, here, true, Settings.DEFAULTS, course);
            finite(drone);
            assertFalse(inside(drone, here), "it moves out of them at once");
        }
        assertEquals(here, Flight.follow(here, there, true, Settings.DEFAULTS, new Course()));
        where[0] = there;
        assertEquals(here, Flight.pursue(here, z, Settings.DEFAULTS, new Course(), (a, b) -> true));
        assertEquals(at(1, 2, 3, 40), here, "a location given to it never changes");
    }

    @Test
    void facingLooksAtTheTarget() {
        Location from = at(0, 64, 0, 77);
        for (Location target : List.of(at(3, 70, -5, 0), at(-4, 60, 2, 0), at(0, 64, 9, 0), at(-1, 64, -1, 0))) {
            Location f = Flight.facing(from, target);
            assertEquals(0, f.distance(from), 0);
            assertEquals(1, f.getDirection().dot(target.toVector().subtract(from.toVector()).normalize()), 1e-6);
        }
        Location up = Flight.facing(from, at(0, 80, 0, 0));
        assertEquals(-90, up.getPitch(), 1e-3);
        assertEquals(77, up.getYaw(), "straight up: it keeps its side");
        assertEquals(at(0, 64, 0, 77), from);
    }
}
