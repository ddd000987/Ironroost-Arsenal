package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.explode.Explosive;
import tw.sunlittown.ironroost.target.AirThreat;
import tw.sunlittown.turrets.platform.OrderMark;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The guided launcher: holding the shoot key raises it and locks on, a left click fires; its missile then finds its own way. */
class GuidedLauncherTest {

    private static final int LOCK = 40;

    @TempDir
    Path dir;
    BlastWorld b;

    @BeforeEach
    void setUp() {
        b = new BlastWorld(dir, List.of());
        b.hold("guided-launcher", 1);
        b.w.platform.visuals.seesMarks = true;
        lookAt(new Vector(0, 64.9, 30));
    }

    private void lookAt(Vector to) {
        Vector way = to.clone().subtract(b.guns().port().eye(b.ann.player).toVector());
        b.w.port().look(b.ann.player, (float) Math.toDegrees(Math.atan2(-way.getX(), way.getZ())),
                (float) Math.toDegrees(-Math.asin(way.getY() / way.length())));
    }

    private void left() {
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
    }

    /** The shoot key held down: the game repeats it every 4 ticks. */
    private void hold(int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (i % 4 == 0) {
                b.pull();
            }
            b.ticks(1);
        }
    }

    /** The shoot key is let go: the server notices when no press has come for a while. */
    private void letGo() {
        b.ticks(GunFiring.HOLD_TICKS + 1);
    }

    private boolean raised() {
        return b.guns().holder(b.ann.player).zooming();
    }

    /** Held until the launcher is up and the lock has begun. */
    private void aim() {
        hold(8);
    }

    private boolean locking() {
        return b.guns().locks().locking(b.ann.id);
    }

    private int flying() {
        return b.guns().explosions().flying().size();
    }

    /** Where the missile was on each tick until it was gone. */
    private List<Vector> flight() {
        List<Vector> way = new ArrayList<>();
        while (flying() > 0 && way.size() < 400) {
            way.add(b.guns().explosions().flying().getFirst().position());
            b.ticks(1);
        }
        return way;
    }

    private long marks() {
        return b.w.platform.visuals.marks.stream().filter(m -> m.kind() == OrderMark.LOCK).count();
    }

    @Test
    void holdingLocksOnAndALeftClickFires() {
        b.zombie(0, 64, 30);
        hold(4);
        assertTrue(raised());
        assertFalse(locking(), "it has to be up first");
        hold(LOCK / 2);
        assertTrue(locking());
        assertEquals(0, marks());
        hold(LOCK);
        assertTrue(marks() > 0, "the arrow over its head");
        hold(LOCK * 2);
        assertTrue(locking(), "for as long as the key is held");
        assertEquals(0, flying());
        left();
        assertEquals(1, flying(), "at once");
        assertFalse(locking());
        assertEquals(0, b.guns().holder(b.ann.player).current().magazine());
        assertEquals(29, b.guns().holder(b.ann.player).current().durability());
        letGo();
        assertFalse(raised(), "lowered again");
        assertEquals(1, flying());
    }

    @Test
    void lettingGoCallsItOff() {
        b.zombie(0, 64, 30);
        hold(LOCK + 12);
        assertTrue(marks() > 0);
        letGo();
        assertFalse(locking());
        assertFalse(raised());
        left();
        b.ticks(2);
        assertEquals(0, flying());
        assertEquals(1, b.guns().holder(b.ann.player).current().magazine());
        hold(12);
        assertTrue(locking(), "a new press starts again");
    }

    @Test
    void aLeftClickTooEarlyFiresNothingAndKeepsTheLock() {
        b.zombie(0, 64, 30);
        hold(LOCK - 4);
        left();
        assertEquals(0, flying());
        assertTrue(locking());
        hold(16);
        assertEquals(0, flying(), "it isn't remembered");
        left();
        assertEquals(1, flying());
    }

    @Test
    void aLeftClickAloneDoesNothing() {
        b.zombie(0, 64, 30);
        left();
        b.ticks(6);
        assertFalse(raised());
        assertFalse(locking());
        assertEquals(0, flying());
    }

    @Test
    void theKeyHasToBeLetGoAfterAShot() {
        when(b.ann.player.hasPermission(GunsCore.PERM_INFINITE)).thenReturn(true);
        b.zombie(0, 64, 30);
        hold(LOCK + 12);
        left();
        assertEquals(1, flying());
        hold(60);
        assertFalse(locking(), "still held from before");
        letGo();
        hold(12);
        assertTrue(locking());
    }

    @Test
    void anotherSlotEndsItWithoutAShot() {
        b.zombie(0, 64, 30);
        hold(LOCK + 12);
        assertTrue(locking());
        b.w.port().select(b.ann.player, 1);
        b.guns().keys().slotChanged(b.ann.player, 1);
        letGo();
        assertFalse(locking());
        assertEquals(0, flying());
    }

    @Test
    void itFiresNothingForWhoMayNotUseItAnyMore() {
        b.zombie(0, 64, 30);
        hold(LOCK + 12);
        b.ann.denied.add("ironroost.arsenal.gun.use");
        left();
        assertEquals(0, flying());
    }

    @Test
    void aShotAnotherPluginStopsTakesNothing() {
        b.zombie(0, 64, 30);
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof tw.sunlittown.ironroost.api.event.GunShootEvent s) {
                s.setCancelled(true);
            }
        });
        aim();
        hold(LOCK + 2);
        left();
        assertEquals(0, flying());
        assertTrue(locking(), "another click may try again");
        assertEquals(1, b.guns().holder(b.ann.player).current().magazine());
        assertEquals(30, b.guns().holder(b.ann.player).current().durability());
    }

    @Test
    void aLookAwayIsForgivenAWhileAndAWallEndsIt() {
        b.zombie(0, 64, 30);
        aim();
        hold(8);
        lookAt(new Vector(20, 65, 30));
        hold(4);
        assertTrue(locking());
        lookAt(new Vector(0, 64.9, 30));
        hold(8);
        assertTrue(locking());
        b.stoneWall(15);
        b.pull();
        b.ticks(4);
        b.pull();
        b.ticks(4);
        b.pull();
        b.ticks(2);
        assertTrue(locking());
        b.ticks(1);
        assertFalse(locking());
    }

    @Test
    void whatIsTooNearOrNotThereIsNotLockedOnto() {
        LivingEntity near = b.zombie(0, 64, 5);
        lookAt(new Vector(0, 64.9, 5));
        aim();
        hold(8);
        assertFalse(locking());
        b.w.port().entities.remove(near);
        lookAt(new Vector(0, 100, 30));
        hold(8);
        assertFalse(locking(), "the sky");
    }

    private void fireAt(boolean direct) {
        if (direct) {
            b.guns().keys().input(b.ann.player, GunTrigger.Key.SWAP_HANDS);
            assertEquals(FireMode.DIRECT, b.w.inSlot(b.ann, 0).mode(), "kept on the item");
        }
        aim();
        hold(LOCK + 2);
        left();
        assertEquals(1, flying());
    }

    @Test
    void directItIsPushedOutThenLightsUpAndFollows() {
        LivingEntity zombie = b.zombie(0, 64, 30);
        fireAt(true);
        Location moved = new Location(Mocks.WORLD, 4, 64, 34);
        when(zombie.getLocation()).thenAnswer(i -> moved.clone());
        List<Vector> way = flight();
        double pushed = way.get(6).distance(way.getFirst());
        assertTrue(pushed > 2 && pushed < 5, "slowly at first: " + pushed);
        double most = 0;
        for (int i = 1; i < way.size(); i++) {
            most = Math.max(most, way.get(i).distance(way.get(i - 1)));
        }
        assertTrue(most > 1.8 && most <= 2.51, "then up to 50 blocks a second: " + most);
        assertTrue(way.stream().allMatch(v -> v.getY() < 68), "low");
        assertTrue(b.blasts().getLast().at().distance(moved) < 2, "where it is now: " + b.blasts().getLast().at());
        assertTrue(b.w.platform.droneHits.stream().anyMatch(h -> h.target() == zombie));
        assertTrue(b.w.platform.visuals.particles.contains("CAMPFIRE_COSY_SMOKE"));
        assertTrue(b.w.port().bulletEvents.stream().anyMatch(e -> e.endsWith(" lightning_rod as GUIDED")));
    }

    /** How far below level the missile flew a few blocks before it was there (degrees). */
    private static double fall(List<Vector> way) {
        Vector last = way.get(way.size() - 3).clone().subtract(way.get(way.size() - 4));
        return Math.toDegrees(Math.atan2(-last.getY(), Math.hypot(last.getX(), last.getZ())));
    }

    private static double top(List<Vector> way) {
        return way.stream().mapToDouble(Vector::getY).max().orElseThrow();
    }

    @Test
    void fromAboveItClimbsInACurveAndDivesWithoutSlowingDown() {
        for (int z : new int[] {12, 25, 55, 90}) {
            setUp();
            b.zombie(0, 64, z);
            lookAt(new Vector(0, 64.9, z));
            fireAt(false);
            List<Vector> way = flight();
            double top = top(way) - 65;
            assertTrue(top > 7 && top < Math.max(13, z / 3.0 + 1), z + ": as high as fits the distance: " + top);
            double fall = fall(way);
            assertTrue(z == 12 ? fall > 50 && fall < 110 : fall > 50 && fall < 70, z + ": steeply down: " + fall);
            double before = 0;
            for (int i = 10; i < way.size() - 1; i++) {
                double step = way.get(i).distance(way.get(i - 1));
                assertTrue(step >= before - 0.01, z + ": slower at " + way.get(i));
                before = step;
            }
            assertTrue(way.stream().allMatch(v -> v.getY() > 64), z + ": never into the ground");
            assertTrue(b.blasts().getLast().at().distance(new Location(Mocks.WORLD, 0, 65, z)) < 2, z + ": there");
        }
    }

    /** How far a place is from the way the missile flew. */
    private static double off(List<Vector> way, Vector place) {
        double best = Double.MAX_VALUE;
        for (int i = 1; i < way.size(); i++) {
            Vector a = way.get(i - 1), step = way.get(i).clone().subtract(a);
            double t = Math.clamp(place.clone().subtract(a).dot(step) / step.lengthSquared(), 0, 1);
            best = Math.min(best, a.clone().add(step.multiply(t)).distance(place));
        }
        return best;
    }

    @Test
    void itsSmokeStaysOnItsWay() {
        for (int z : new int[] {15, 40, 90}) {
            setUp();
            b.zombie(0, 64, z);
            lookAt(new Vector(0, 64.9, z));
            fireAt(false);
            b.w.platform.visuals.particles.clear();
            b.w.platform.visuals.particlesAt.clear();
            List<Vector> way = flight();
            int puffs = 0;
            for (int i = 0; i < b.w.platform.visuals.particlesAt.size(); i++) {
                Vector at = b.w.platform.visuals.particlesAt.get(i).toVector();
                if (b.w.platform.visuals.particles.get(i).equals("CAMPFIRE_COSY_SMOKE")) {
                    puffs++;
                    assertTrue(off(way, at) < 0.7, z + ": " + off(way, at) + " beside it at " + at);
                    assertTrue(at.getY() > 65, z + ": not on the ground: " + at);
                }
            }
            assertTrue(puffs > 10);
        }
    }

    @Test
    void itLeavesTheTubeUpwardsAndTurnsInACurve() {
        for (boolean direct : new boolean[] {false, true}) {
            setUp();
            b.zombie(0, 64, 60);
            lookAt(new Vector(0, 64.9, 60));
            fireAt(direct);
            List<Vector> way = flight();
            for (int i = 2; i < way.size() - 4; i++) {
                assertTrue(i > 12 || way.get(i).getY() > 65.5, "it doesn't sink: " + way.get(i));
                double turn = Math.toDegrees(way.get(i).clone().subtract(way.get(i - 1))
                        .angle(way.get(i - 1).clone().subtract(way.get(i - 2))));
                assertTrue(turn < 25, "a sharp turn of " + turn + " at " + way.get(i));
            }
        }
    }

    @Test
    void fromAboveItHitsWhoRuns() {
        for (double speed : new double[] {0.25, -0.25}) {
            setUp();
            LivingEntity zombie = b.zombie(0, 64, 40);
            lookAt(new Vector(0, 64.9, 40));
            fireAt(false);
            Location at = new Location(Mocks.WORLD, 0, 64, 40);
            when(zombie.getLocation()).thenAnswer(i -> at.clone());
            for (int i = 0; i < 200 && flying() > 0; i++) {
                at.add(speed / 2, 0, speed);
                b.ticks(1);
            }
            assertTrue(b.blasts().getLast().at().distance(at) < 2.5, "at " + b.blasts().getLast().at());
        }
    }

    @Test
    void directItArchesTheMoreTheFartherItFlies() {
        double before = 0;
        for (int z : new int[] {20, 50, 90}) {
            setUp();
            b.zombie(0, 64, z);
            lookAt(new Vector(0, 64.9, z));
            fireAt(true);
            List<Vector> way = flight();
            double over = top(way) - 65.6;
            assertTrue(over > before + 0.3 && over < z * 0.08, z + ": " + over);
            before = over;
            assertTrue(b.blasts().getLast().at().distance(new Location(Mocks.WORLD, 0, 65, z)) < 2, z + ": there");
        }
        assertTrue(before > 4, "well seen from far away: " + before);
    }

    @Test
    void directItFliesStraightUnderARoof() {
        b.zombie(0, 64, 50);
        lookAt(new Vector(0, 64.9, 50));
        b.w.port().walls.add(new BoundingBox(-5, 67, 10, 5, 68, 60));
        fireAt(true);
        List<Vector> way = flight();
        assertTrue(top(way) < 66, "at most " + top(way));
        assertTrue(b.blasts().getLast().at().distance(new Location(Mocks.WORLD, 0, 65, 50)) < 2);
    }

    @Test
    void aRoofStopsIt() {
        b.zombie(0, 64, 30);
        b.w.port().walls.add(new BoundingBox(-5, 72, 15, 5, 73, 35));
        fireAt(false);
        flight();
        assertEquals(73, b.blasts().getLast().at().getY(), 0.5);
    }

    @Test
    void aPlaceCanBeLockedOntoToo() {
        lookAt(new Vector(0, 64, 30));
        fireAt(false);
        flight();
        assertTrue(b.blasts().getLast().at().distance(new Location(Mocks.WORLD, 0, 64, 30)) < 1.5);
    }

    @Test
    void itFliesToWhereSomebodyWasLastSeen() {
        LivingEntity zombie = b.zombie(0, 64, 30);
        fireAt(true);
        b.ticks(3);
        b.w.port().entities.remove(zombie);
        when(zombie.isValid()).thenReturn(false);
        flight();
        assertTrue(b.blasts().getLast().at().distance(new Location(Mocks.WORLD, 0, 65, 30)) < 1.5);
    }

    @Test
    void antiAirGunsCanShootItDown() {
        b.zombie(0, 64, 30);
        fireAt(false);
        b.ticks(15);
        List<AirThreat> all = new ArrayList<>();
        b.guns().explosions().each(all::add);
        AirThreat t = all.getFirst();
        assertEquals(AirThreat.Kind.MISSILE, t.kind());
        assertTrue(t.comesNear(new Location(Mocks.WORLD, 3, 64, 30), 6), "though it climbs now");
        assertFalse(t.comesNear(new Location(Mocks.WORLD, 50, 64, -50), 6));
        t.shotDown();
        assertEquals(0, flying());
        assertTrue(b.blasts().isEmpty());
    }

    @Test
    void aPlayerHearsThatTheyAreLockedOnto() {
        Mocks.TestPlayer bob = b.w.join("Bob");
        bob.location = new Location(Mocks.WORLD, 0, 64, 30);
        b.w.port().entities.add(bob.player);
        aim();
        hold(8);
        assertFalse(locking(), "nobody the player can't see (vanished)");
        when(b.ann.player.canSee(bob.player)).thenReturn(true);
        hold(12);
        assertTrue(locking());
        verify(bob.player, atLeastOnce()).playSound(any(Location.class), eq("minecraft:block.note_block.bell"), anyFloat(), anyFloat());
        verify(b.ann.player, atLeastOnce()).playSound(any(Location.class), eq("minecraft:block.note_block.bit"), anyFloat(), anyFloat());
    }
}
