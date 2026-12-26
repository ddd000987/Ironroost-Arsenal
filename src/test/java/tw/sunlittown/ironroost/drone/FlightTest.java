package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    private static final Flight.PathCheck FREE = (from, to) -> true;
    /** It goes along with every step; and what players get. */
    private static final Flight.Leash TIGHT = new Flight.Leash(0, 0);
    private static final Flight.Leash LEASH = new Flight.Leash(3, 9);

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
        Settings s = read("flight: {side: -2, pursue: {height: 9}}", problems);
        assertEquals(-2, s.side());
        assertEquals(9, s.above());
        assertEquals(Settings.DEFAULTS.height(), s.height());
        assertEquals(Settings.DEFAULTS.speed(), s.speed());
        assertEquals(List.of(), problems);
    }

    @Test
    void aValueThatCantBeUsedIsReportedAndReplaced() {
        for (String key : List.of("side", "behind", "height", "hover-height", "smoothing", "catch-up-speed",
                "pursue.height", "speed")) {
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
        assertEquals(Settings.DEFAULTS, read("flight: {smoothing: -1, height: -3, speed: 0}", problems));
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
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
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
            Location next = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, new Course(), FREE);
            assertEquals(0, next.distance(drone), 0.02, "it is there already");
            assertEquals(owner.getYaw(), next.getYaw());
        }
    }

    @Test
    void aStationaryDroneHoversAboveThePlace() {
        Location owner = at(5, 64, 5, 30);
        Location drone = Flight.spawnPoint(owner, true, Settings.DEFAULTS, FREE);
        assertEquals(0, sideways(drone, owner), 1e-9);
        assertTrue(drone.getY() > owner.getY() + 1.5);
    }

    @Test
    void itRestsBesideAnOwnerWhoStandsStill() {
        Location owner = at(0, 64, 0, 0);
        Location drone = at(12, 70, 3, 0);
        Course course = new Course();
        for (int i = 0; i < 60; i++) {
            drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
        }
        assertEquals(drone, Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE), "it doesn't creep on for ever");
        assertEquals(0, drone.distance(Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE)), 0.02);
    }

    @Test
    void itKeepsUpWithAnOwnerWhoSprintsJumpsAndFalls() {
        // blocks a tick: sprinting and jumping, the fastest horse, a rocket with an elytra, falling as fast as one can
        double[][] speeds = {{0.28, 0}, {0.36, 0}, {0.75, 0}, {2.5, 0}, {0, -3.9}};
        double[] most = {3, 3, 4, 6, 6};
        for (int k = 0; k < speeds.length; k++) {
            for (int yaw = 0; yaw < 360; yaw += 45) {
                Location owner = at(0, 200, 0, yaw);
                Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
                Course course = new Course();
                for (int i = 0; i < 40; i++) {
                    owner.add(owner.getDirection().multiply(speeds[k][0])).add(0, speeds[k][1], 0);
                    drone = Flight.follow(drone, owner, false, TIGHT, Settings.DEFAULTS, course, FREE);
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
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
        Course course = new Course();
        double height = drone.getY();
        drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
        for (int i = 0; i < 10 * JUMP.length; i++) {
            double up = JUMP[i % JUMP.length];
            owner.add(0, 0, 0.33).setY(64 + up);
            drone = Flight.follow(drone, owner, up == 0, TIGHT, Settings.DEFAULTS, course, FREE);
            assertEquals(height, drone.getY(), 1e-9, "tick " + i);
            assertTrue(sideways(drone, owner) < 3, "it still keeps up");
            assertFalse(inside(drone, owner));
        }
    }

    @Test
    void itTakesAStepGently() {
        for (double step : new double[]{0.5, 1, -1}) {
            Location owner = at(0, 64, 0, 0);
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
            Course course = new Course();
            double start = drone.getY();
            drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
            owner.setY(64 + step);
            for (int i = 0; i < 40; i++) {
                double before = drone.getY();
                drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
                assertTrue(Math.abs(drone.getY() - before) < 0.25, "step " + step + ", tick " + i);
                assertTrue((drone.getY() - before) * step >= 0, "straight there, not to and fro");
            }
            assertEquals(start + step, drone.getY(), 0.03);
        }
    }

    @Test
    void itGoesAlongWithAnOwnerWhoReallyFliesAndStopsThere() {
        Location owner = at(0, 64, 0, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
        Course course = new Course();
        drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
        for (int i = 0; i < 60; i++) {
            owner.add(0, 0.375, 0); // straight up, as in creative mode
            drone = Flight.follow(drone, owner, false, TIGHT, Settings.DEFAULTS, course, FREE);
            assertTrue(drone.distance(owner) < 3, "tick " + i + ": " + drone.distance(owner));
        }
        owner.add(0, 0.9, 0);
        for (int i = 0; i < 60; i++) {
            drone = Flight.follow(drone, owner, false, TIGHT, Settings.DEFAULTS, course, FREE);
        }
        assertEquals(owner.getY() + Settings.DEFAULTS.height(), drone.getY(), 0.03, "level with an owner who hovers");
    }

    @Test
    void itGoesAroundAnOwnerWhoTurnsOrStandsInItsWay() {
        for (int turn = -180; turn <= 180; turn += 20) {
            Location owner = at(0, 64, 0, 0);
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
            Course course = new Course();
            drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
            owner.setYaw(turn);
            owner.add(0, 0, 0.1); // one step the other way
            for (int i = 0; i < 60; i++) {
                drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
                assertFalse(inside(drone, owner), "turn " + turn + ", tick " + i + ": " + drone);
            }
            assertEquals(0, drone.distance(Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE)), 0.1, "turn " + turn);
        }
        // coming back from every side, also straight through them
        for (int side = 0; side < 360; side += 5) {
            Location owner = at(0, 64, 0, 0);
            Location spot = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
            double a = Math.atan2(spot.getZ(), spot.getX()) + Math.toRadians(side);
            Location drone = at(Math.cos(a) * 9, 65, Math.sin(a) * 9, 0);
            Course course = new Course();
            for (int i = 0; i < 60; i++) {
                Location next = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
                assertFalse(inside(next, owner), "from " + side + ": " + next);
                assertTrue(next.distance(drone) < 1.5, "it flies back, it doesn't jump");
                drone = next;
            }
            assertEquals(0, drone.distance(spot), 0.1, "from " + side);
        }
    }

    @Test
    void lookingAroundLeavesItWhereItIs() {
        Location owner = at(0, 64, 0, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
        Course course = new Course();
        drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
        for (int i = 0; i < 100; i++) {
            owner.setYaw(i * 17);
            owner.setPitch(i % 90);
            assertEquals(drone, Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE));
        }
        owner.setYaw(90);
        for (int i = 0; i < 40; i++) {
            owner.add(-0.2, 0, 0); // they walk the way they look
            drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
        }
        for (int i = 0; i < 40; i++) {
            drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, FREE);
        }
        assertEquals(0, drone.distance(Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE)), 0.1, "on their right again");
    }

    /** One tick with the follow distance players get. */
    private static Location near(Location drone, Location owner, Course course, Flight.PathCheck path) {
        return Flight.follow(drone, owner, true, LEASH, Settings.DEFAULTS, course, path);
    }

    @Test
    void aFewStepsLeaveItWhereItIsHoweverManyTheyAre() {
        Location owner = at(0, 64, 0, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
        Course course = new Course();
        drone = near(drone, owner, course, FREE);
        for (int i = 0; i < 400; i++) { // around and around, 2.9 blocks from where they stood, on the side it isn't on
            double a = Math.PI / 2 * Math.sin(i * 0.1);
            owner.setX(2.9 * Math.cos(a));
            owner.setZ(2.9 * Math.sin(a));
            owner.setYaw(i * 17);
            owner.setY(64 + JUMP[i % JUMP.length]);
            assertEquals(drone, Flight.follow(drone, owner, owner.getY() == 64, LEASH, Settings.DEFAULTS, course, FREE), "tick " + i);
        }
    }

    @Test
    void aBitFartherItComesCloserWithoutGoingAround() {
        for (int way = 0; way < 360; way += 15) {
            Location owner = at(0, 64, 0, 0);
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
            Course course = new Course();
            drone = near(drone, owner, course, FREE);
            Location start = drone.clone();
            double x = Math.cos(Math.toRadians(way)), z = Math.sin(Math.toRadians(way));
            owner.setYaw((float) Math.toDegrees(Math.atan2(-x, z)));
            double flown = 0;
            double before = 0;
            for (int i = 1; i <= 80; i++) {
                if (i <= 35) {
                    owner.add(x * 0.2, 0, z * 0.2); // seven blocks
                }
                Location next = near(drone, owner, course, FREE);
                double step = next.distance(drone);
                if (i < 15 && sideways(drone, owner) > 0.8) {
                    assertEquals(0, step, 1e-9, "not yet, way " + way);
                }
                if (sideways(drone, owner) > 1) {
                    assertTrue(step - before < 0.1, "gently, way " + way + ": " + before + " to " + step);
                }
                assertFalse(inside(next, owner), "way " + way);
                assertTrue(sideways(next, owner) < 6, "way " + way);
                flown += step;
                before = step;
                drone = next;
            }
            assertTrue(sideways(drone, owner) < 1.35, "near them, way " + way + ": " + sideways(drone, owner));
            assertTrue(flown < start.distance(drone) + 1.3, "the short way (or around them), way " + way + ": " + flown);
            assertEquals(1, Flight.facing(drone, owner).getDirection().setY(0).normalize()
                    .dot(drone.getDirection()), 1e-3, "it looks at them, way " + way);
            // there it rests again, and another few steps start from here
            assertEquals(drone, near(drone, owner, course, FREE));
            owner.add((owner.getX() - drone.getX()) * 0.5, 0, (owner.getZ() - drone.getZ()) * 0.5);
            assertEquals(drone, near(drone, owner, course, FREE), "way " + way);
        }
    }

    @Test
    void farAwayItTakesItsPlaceUntilTheyStopAndThenRestsAgain() {
        Location owner = at(0, 64, 0, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
        Course course = new Course();
        drone = near(drone, owner, course, FREE);
        owner.setYaw(90); // west: the right hand is north
        double before = 0;
        for (int i = 1; i <= 80; i++) {
            owner.add(-0.28, 0, 0);
            Location next = near(drone, owner, course, FREE);
            double step = next.distance(drone);
            assertTrue(Math.abs(step - before) < 0.45, "no jerk: " + before + " to " + step);
            assertTrue(next.distance(owner) < 6.5, "it keeps up: " + next.distance(owner));
            before = step;
            drone = next;
        }
        assertTrue(drone.getZ() < -1, "on their right: " + drone);
        for (int i = 0; i < 40; i++) {
            drone = near(drone, owner, course, FREE);
        }
        assertEquals(0, drone.distance(Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE)), 0.02);
        owner.setYaw(0);
        owner.add(-0.5, 0, 1); // from where they stand now it is a few steps again
        assertEquals(drone, near(drone, owner, course, FREE));
    }

    @Test
    void itMakesWayForAnOwnerWhoWalksIntoIt() {
        for (int from = 0; from < 360; from += 5) {
            Location owner = at(0, 64, 0, 0);
            Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
            Course course = new Course();
            drone = near(drone, owner, course, FREE);
            Location rests = drone.clone();
            // past the drone in a line that ends 1.9 blocks from where they stood
            double x = 1.9 * Math.cos(Math.toRadians(from)), z = 1.9 * Math.sin(Math.toRadians(from));
            for (int i = 1; i <= 10; i++) {
                owner.setX(x * i / 10);
                owner.setZ(z * i / 10);
                drone = near(drone, owner, course, FREE);
                assertFalse(inside(drone, owner), "from " + from + ", step " + i);
            }
            assertTrue(sideways(drone, rests) < 1.2, "only aside, from " + from + ": " + sideways(drone, rests));
            double ahead = (drone.getX() - owner.getX()) * x / 1.9 + (drone.getZ() - owner.getZ()) * z / 1.9;
            assertTrue(sideways(drone, owner) > 1 || ahead < 0.5, "not pushed along in front of them, from " + from + ": " + ahead);
        }
    }

    @Test
    void stairsAndABlockInItsPlaceMakeItMoveAtOnce() {
        Location owner = at(0.5, 64, 0.5, 0);
        Location start = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
        for (double up : new double[] {1, 2, -2}) {
            Course course = new Course();
            Location drone = near(start, owner, course, FREE);
            Location there = owner.clone().add(0.5, up, 0);
            for (int i = 0; i < 60; i++) {
                drone = near(drone, there, course, FREE);
            }
            assertEquals(Math.abs(up) > 1.5, Math.abs(drone.getY() - start.getY()) > 1, up + " blocks up");
        }
        // someone builds where the drone is
        boolean[] built = {false};
        Blocks world = new Blocks(b -> b[1] < 64 || built[0] && b[0] == (int) Math.floor(start.getX())
                && b[2] == (int) Math.floor(start.getZ()) && b[1] == 65);
        Course course = new Course();
        Location drone = near(start, owner, course, world);
        assertEquals(start, drone);
        built[0] = true;
        for (int i = 0; i < 80; i++) {
            drone = near(drone, owner, course, world);
        }
        assertTrue(world.fits(drone) && drone.distance(start) > 0.3, "it went elsewhere: " + drone);
    }

    @Test
    void calledInTheAirItComesDownWithItsOwner() {
        Location owner = at(0, 65.2, 0, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE);
        Course course = new Course();
        drone = Flight.follow(drone, owner, false, LEASH, Settings.DEFAULTS, course, FREE);
        owner.setY(64);
        for (int i = 0; i < 40; i++) {
            drone = near(drone, owner, course, FREE);
        }
        assertEquals(64 + Settings.DEFAULTS.height(), drone.getY(), 0.05);
    }

    @Test
    void theFollowDistancesAreReadAndChecked() throws InvalidConfigurationException {
        for (String[] c : new String[][] {{"0", "0"}, {"3.5", "3.5"}, {"-1", null}, {".nan", null}, {"100", null}}) {
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString("drones: {follow: {distance: " + c[0] + ", side-distance: " + c[0] + "}}");
            List<String> problems = new ArrayList<>();
            Flight.Leash expected = c[1] == null ? LEASH : new Flight.Leash(Double.parseDouble(c[1]), Double.parseDouble(c[1]));
            assertEquals(expected, DroneSettings.read(y.getConfigurationSection("drones"), problems).leash());
            assertEquals(c[1] == null ? 2 : 0, problems.size(), problems.toString());
        }
    }

    @Test
    void itTurnsSmoothlyAndTheShortWay() {
        float yaw = 170;
        for (int i = 0; i < 20; i++) {
            float next = Flight.turned(yaw, -100);
            assertTrue(Math.abs(Math.IEEEremainder(next - yaw, 360)) <= 30.001, "at most 30 degrees a tick");
            assertTrue(next >= yaw || next == -100, "through 180, not back over 0");
            yaw = next;
        }
        assertEquals(-100, yaw);
    }

    // ------------------------------------------------------------------ blocks around the owner

    /** A world of whole blocks: the way is clear if no point of it is in a solid one. */
    private record Blocks(java.util.function.Predicate<int[]> solid) implements Flight.PathCheck {
        boolean in(double x, double y, double z) {
            return solid.test(new int[] {(int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)});
        }

        @Override
        public boolean clear(Location from, Location to) {
            int n = (int) Math.ceil(from.distance(to) / 0.05) + 1;
            for (int i = 0; i <= n; i++) {
                double p = (double) i / n;
                if (in(from.getX() + (to.getX() - from.getX()) * p, from.getY() + (to.getY() - from.getY()) * p,
                        from.getZ() + (to.getZ() - from.getZ()) * p)) {
                    return false;
                }
            }
            return true;
        }

        /** What players see of a drone here touches no block. */
        boolean fits(Location drone) {
            return !in(drone.getX(), drone.getY() + 0.3, drone.getZ()) && !in(drone.getX(), drone.getY() + 0.9, drone.getZ());
        }
    }

    /** The owner walks these steps; the drone must always fit and stay near. Returns where it is in the end. */
    private static Location walk(Blocks world, Location owner, Flight.Leash leash, double[][] legs) {
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, world);
        assertTrue(world.fits(drone), "it appears in " + drone);
        Course course = new Course();
        for (double[] leg : legs) {
            owner.setYaw((float) Math.toDegrees(Math.atan2(-leg[0], leg[1])));
            int steps = (int) Math.ceil(Math.hypot(leg[0], leg[1]) / 0.25);
            for (int i = 0; i < steps + 30; i++) { // and a rest after each leg
                if (i < steps) {
                    owner.add(leg[0] / steps, 0, leg[1] / steps);
                }
                assertTrue(!world.in(owner.getX(), owner.getY() + 0.1, owner.getZ()), "the test walks through a block: " + owner);
                Location next = Flight.follow(drone, owner, true, leash, Settings.DEFAULTS, course, world);
                assertTrue(world.fits(next), "in a block: " + next + ", owner " + owner);
                assertTrue(next.distance(owner) < 7, "left behind: " + next + ", owner " + owner);
                drone = next;
            }
        }
        return drone;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void itTakesAnotherPlaceBesideAWall(boolean rests) {
        // facing south (+z), the right hand is west (-x): a wall right there
        Blocks wall = new Blocks(b -> b[0] < 0 || b[1] < 64);
        Location owner = at(0.4, 64, 0.5, 0);
        Location drone = walk(wall, owner, rests ? LEASH : TIGHT, new double[][] {{0, 12}});
        assertTrue(drone.getX() > 0.2 && sideways(drone, owner) > 0.7, "beside them on this side of the wall: " + drone);
        // away from the wall it goes back to their right
        drone = walk(wall, owner, rests ? LEASH : TIGHT, new double[][] {{8, 0}, {0, 11}});
        assertEquals(0, drone.distance(Flight.spawnPoint(owner, false, Settings.DEFAULTS, FREE)), 0.1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void itFollowsThroughANarrowTunnelWithBends(boolean rests) {
        // two high and one wide: south, east, south again
        Blocks tunnel = new Blocks(b -> !((b[1] == 64 || b[1] == 65)
                && (b[0] == 0 && b[2] >= 0 && b[2] <= 10 || b[2] == 10 && b[0] >= 0 && b[0] <= 10 || b[0] == 10 && b[2] >= 10 && b[2] <= 20)));
        Location owner = at(0.5, 64, 0.5, 0);
        Location drone = walk(tunnel, owner, rests ? LEASH : TIGHT, new double[][] {{0, 10}, {10, 0}, {0, 9}});
        assertTrue(drone.distance(owner) < 3, "with them at the end: " + drone);
        drone = walk(tunnel, owner, rests ? LEASH : TIGHT, new double[][] {{0, -9}, {-10, 0}});
        assertTrue(drone.distance(owner) < 3, "and back: " + drone);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void itCrawlsAlongThroughAHoleOneBlockHigh(boolean rests) {
        Blocks hole = new Blocks(b -> b[1] < 64 || b[2] >= 5 && b[2] <= 12 && !(b[1] == 64 && b[0] == 0));
        Location owner = at(0.5, 64, 0.5, 0);
        Location drone = walk(hole, owner, rests ? LEASH : TIGHT, new double[][] {{0, 8}, {0, 10}});
        assertTrue(drone.distance(owner) < 3, "out on the other side: " + drone);
    }

    @Test
    void shutInBehindADoorItIsBesideItsOwnerAgainAfterAMoment() {
        boolean[] shut = {false};
        Blocks room = new Blocks(b -> b[1] < 64 || b[1] > 70 || b[2] == 5 && (shut[0] || b[0] != 0 || b[1] > 65));
        Location owner = at(0.5, 64, 2.5, 0);
        Location drone = Flight.spawnPoint(owner, false, Settings.DEFAULTS, room);
        Course course = new Course();
        drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, room);
        owner.setZ(8.5);
        shut[0] = true;
        int ticks = 0;
        while (drone.getZ() < 5 && ticks < 100) {
            drone = Flight.follow(drone, owner, true, TIGHT, Settings.DEFAULTS, course, room);
            assertTrue(room.fits(drone));
            ticks++;
        }
        assertTrue(ticks > 10 && ticks < 30, "about a second: " + ticks);
        assertTrue(drone.distance(owner) < 3);
    }

    // ------------------------------------------------------------------ pursuing

    private static Zombie moving(Location[] where) {
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 0, 0, 20);
        when(z.getLocation()).thenAnswer(i -> where[0].clone());
        return z;
    }

    @Test
    void itKeepsItsDistanceFromATargetThatRunsAndThenStays() {
        Location[] where = {at(20, 64, 0, 0)};
        Zombie z = moving(where);
        Location drone = at(0, 65, 0, 0);
        Course course = new Course();
        for (int i = 0; i < 300; i++) {
            if (i < 100) {
                where[0].add(0.2, 0, 0.2);
            }
            Location next = Flight.pursue(drone, z, 5, Settings.DEFAULTS, 0.7, course, (a, b) -> true);
            finite(next);
            assertTrue(next.distance(drone) < 1.5, "it never jumps");
            if (i > 100) {
                assertTrue(sideways(next, where[0]) < 7 && sideways(next, where[0]) > 3, "near it: " + sideways(next, where[0]));
            }
            if (i > 200) {
                assertEquals(0, next.distance(drone), 1e-9, "it stays");
            }
            drone = next;
        }
    }

    @Test
    void itGoesAlongWithEveryStepOfATargetAndNeverStopsAndCatchesUp() {
        for (double way : new double[] {0.25, -0.25}) { // away from it, and towards it
            Location[] where = {at(20, 64, 0, 0)};
            Zombie z = moving(where);
            Location drone = at(10, 66, 0, 0);
            Course course = new Course();
            double was = 0, least = 9, most = 0;
            for (int i = 0; i < 200; i++) {
                if (i >= 60 && i < 160) {
                    where[0].add(way, 0, 0);
                    where[0].setY(64 + Math.max(0, 1.2 * Math.sin(i / 2.0))); // it hops along
                }
                Location next = Flight.pursue(drone, z, 6, Settings.DEFAULTS, 0.4, course, FREE);
                double step = next.distance(drone);
                if (i > 60) {
                    assertTrue(Math.abs(step - was) < 0.12, "no jerk: " + was + " then " + step);
                }
                if (i >= 90 && i < 160) {
                    assertEquals(0.25, step, 0.02, "as fast as the target");
                    least = Math.min(least, sideways(next, where[0]));
                    most = Math.max(most, sideways(next, where[0]));
                }
                was = step;
                drone = next;
            }
            assertTrue(most - least < 0.1, "always as far away: " + least + " to " + most);
            assertEquals(0, was, 1e-9, "it rests with the target");
        }
    }

    @Test
    void besideSomebodyItWasSentToItGoesAlongAndStaysWhereItIsWhenTheyComeCloser() {
        Location[] where = {at(0, 64, 0, 0)};
        Zombie z = moving(where);
        Location drone = at(5, 65, 0, 0);
        Course course = new Course();
        for (int i = 0; i < 60; i++) {
            drone = Flight.escort(drone, z, Settings.DEFAULTS, 0.4, course, FREE);
        }
        double beside = sideways(drone, where[0]);
        for (int i = 0; i < 60; i++) {
            where[0].add(-0.2, 0, 0);
            Location next = Flight.escort(drone, z, Settings.DEFAULTS, 0.4, course, FREE);
            assertTrue(i < 15 || Math.abs(next.distance(drone) - 0.2) < 0.02, "" + next.distance(drone));
            drone = next;
        }
        for (int i = 0; i < 40; i++) {
            drone = Flight.escort(drone, z, Settings.DEFAULTS, 0.4, course, FREE);
        }
        where[0].add(beside - 0.9, 0, 0);
        assertEquals(drone, Flight.escort(drone, z, Settings.DEFAULTS, 0.4, course, FREE));
    }

    @Test
    void withAWallBehindItADroneDoesNotClimbAwayFromATargetThatComesCloser() {
        Location[] where = {at(16, 64, 0, 0)};
        Zombie z = moving(where);
        Location drone = at(11, 66, 0, 0);
        Course course = new Course();
        double high = 0;
        for (int i = 0; i < 100; i++) {
            if (i > 40 && i < 50) {
                where[0].add(-0.1, 0, 0);
            }
            drone = Flight.pursue(drone, z, 6, Settings.DEFAULTS, 0.4, course, wall(500));
            high = Math.max(high, drone.getY());
        }
        assertTrue(high < 68, "" + high);
    }

    @Test
    void aPlaceIsOverTheGroundAndInFrontOfAWall() {
        Location up = Flight.post(at(5, 64, 5, 0), new org.bukkit.util.Vector(0, 1, 0), 1.25, FREE);
        assertEquals(65.25, up.getY(), 1e-9, "as high as beside its owner");
        Location side = Flight.post(at(5, 66, 5, 0), new org.bukkit.util.Vector(1, 0, 0), 1.25, FREE);
        assertEquals(66.1, side.getY(), 1e-9, "a little over the point");
        Flight.PathCheck ceiling = (a, b) -> Math.max(a.getY(), b.getY()) < 65.8;
        assertEquals(64.6, Flight.post(at(5, 64, 5, 0), new org.bukkit.util.Vector(0, 1, 0), 1.25, ceiling).getY(), 1e-9, "lower under a ceiling");
        assertEquals(5.8, side.getX(), 1e-9);
        Location drone = at(0, 65, 0, 0);
        Course course = new Course();
        for (int i = 0; i < 100; i++) {
            drone = Flight.station(drone, up, Settings.DEFAULTS, 0.7, course, FREE);
        }
        assertEquals(0, drone.distance(up), 0.05);
        assertFalse(course.stuck());
        for (int i = 0; i < 200; i++) {
            drone = Flight.station(drone, at(30, 64, 5, 0), Settings.DEFAULTS, 0.7, course, wall(500));
        }
        assertTrue(drone.getX() < 10);
        assertTrue(course.stuck(), "it says so once");
        assertFalse(course.stuck());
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
            Location next = Flight.pursue(drone, z, 5, Settings.DEFAULTS, 0.7, course, wall(500));
            assertTrue(next.getX() < 10, "it stays on its side");
            assertTrue(next.getY() < 80, "and doesn't climb for ever");
            drone = next;
        }
        assertEquals(drone, Flight.pursue(drone, z, 5, Settings.DEFAULTS, 0.7, course, wall(500)), "it waits");
        where[0].add(2, 0, 0);
        for (int i = 0; i < 100; i++) {
            drone = Flight.pursue(drone, z, 5, Settings.DEFAULTS, 0.7, course, (a, b) -> true);
        }
        assertTrue(sideways(drone, where[0]) < 7, "the wall is gone and the target moved: on it goes");
    }

    @Test
    void itFliesOverALowWallWithItsHeadClear() {
        Location[] where = {at(20, 64, 0, 0)};
        Zombie z = moving(where);
        Location drone = at(0, 65, 0, 0);
        Course course = new Course();
        for (int i = 0; i < 200; i++) {
            Location next = Flight.pursue(drone, z, 5, Settings.DEFAULTS, 0.7, course, wall(69));
            assertTrue(wall(69).clear(drone, next), "over it, not through it");
            drone = next;
        }
        assertTrue(sideways(drone, where[0]) < 7, "it got there");

        // a ceiling just above its place stops the drone's head, though not its position
        Location low = at(0, 65, 0, 0);
        Flight.PathCheck ceiling = (a, b) -> Math.max(a.getY(), b.getY()) < 66.5;
        for (int i = 0; i < 50; i++) {
            low = Flight.pursue(low, z, 5, Settings.DEFAULTS, 0.7, course, ceiling);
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
            drone = Flight.pursue(drone, z, 5, Settings.DEFAULTS, 0.7, course, (a, b) -> true);
            finite(drone);
        }
        drone = here.clone();
        course = new Course();
        for (int i = 0; i < 20; i++) {
            drone = Flight.follow(drone, here, true, TIGHT, Settings.DEFAULTS, course, FREE);
            finite(drone);
            assertFalse(inside(drone, here), "it moves out of them at once");
        }
        assertEquals(here, Flight.follow(here, there, true, TIGHT, Settings.DEFAULTS, new Course(), FREE));
        where[0] = there;
        assertEquals(here, Flight.pursue(here, z, 5, Settings.DEFAULTS, 0.7, new Course(), (a, b) -> true));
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
