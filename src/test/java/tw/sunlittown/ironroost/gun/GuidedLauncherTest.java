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

/** The guided launcher: holding the shoot key raises it and locks on, letting go fires; its missile then finds its own way. */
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
    void holdingLocksOnAndLettingGoFires() {
        b.zombie(0, 64, 30);
        hold(4);
        assertTrue(raised(), "without a left click");
        assertFalse(locking(), "it has to be up first");
        hold(LOCK / 2);
        assertTrue(locking());
        assertEquals(0, marks());
        hold(LOCK);
        assertTrue(marks() > 0, "the arrow over its head");
        assertEquals(0, flying(), "not while the key is held");
        letGo();
        assertEquals(1, flying());
        assertFalse(locking());
        assertFalse(raised(), "lowered again");
        assertEquals(0, b.guns().holder(b.ann.player).current().magazine());
        assertEquals(24, b.guns().holder(b.ann.player).current().durability());
    }

    @Test
    void aLeftClickCallsItOffUntilTheKeyIsLetGo() {
        b.zombie(0, 64, 30);
        hold(LOCK + 12);
        assertTrue(marks() > 0);
        left();
        assertFalse(locking());
        assertFalse(raised());
        hold(12);
        assertFalse(raised(), "the key is still held from before");
        letGo();
        assertEquals(0, flying());
        assertEquals(1, b.guns().holder(b.ann.player).current().magazine());
        hold(12);
        assertTrue(locking(), "a new press starts again");
    }

    @Test
    void whoAimedWithALeftClickKeepsAiming() {
        b.zombie(0, 64, 30);
        left();
        b.ticks(6);
        assertTrue(raised());
        hold(LOCK + 4);
        letGo();
        assertEquals(1, flying());
        assertTrue(raised());
        left();
        assertFalse(raised());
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
    void lettingGoFiresNothingForWhoMayNotUseItAnyMore() {
        b.zombie(0, 64, 30);
        hold(LOCK + 12);
        b.ann.denied.add("ironroost.arsenal.gun.use");
        letGo();
        assertFalse(locking());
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
        letGo();
        assertEquals(0, flying());
        assertFalse(locking());
        assertEquals(1, b.guns().holder(b.ann.player).current().magazine());
        assertEquals(25, b.guns().holder(b.ann.player).current().durability());
    }

    @Test
    void lettingGoTooEarlyFiresNothing() {
        b.zombie(0, 64, 30);
        hold(LOCK - 4);
        assertTrue(locking());
        letGo();
        assertFalse(locking());
        assertFalse(raised());
        assertEquals(0, flying());
        assertEquals(1, b.guns().holder(b.ann.player).current().magazine());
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
        letGo();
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
        assertTrue(way.stream().allMatch(v -> v.getY() < 67), "straight there");
        assertTrue(b.blasts().getLast().at().distance(moved) < 2, "where it is now: " + b.blasts().getLast().at());
        assertTrue(b.w.platform.droneHits.stream().anyMatch(h -> h.target() == zombie));
        assertTrue(b.w.platform.visuals.particles.contains("CAMPFIRE_COSY_SMOKE"));
        assertTrue(b.w.port().bulletEvents.stream().anyMatch(e -> e.endsWith(" lightning_rod as GUIDED")));
    }

    @Test
    void fromAboveItComesStraightDown() {
        for (int z : new int[] {12, 25, 55}) {
            setUp();
            b.zombie(0, 64, z);
            lookAt(new Vector(0, 64.9, z));
            fireAt(false);
            List<Vector> way = flight();
            double top = way.stream().mapToDouble(Vector::getY).max().orElseThrow();
            assertTrue(top > 80 && top < 99, "over it: " + top);
            for (Vector v : way.subList(way.size() - 8, way.size())) {
                assertTrue(Math.hypot(v.getX(), v.getZ() - z) < 1.5, z + ": beside it at " + v);
            }
            assertTrue(b.blasts().getLast().at().distance(new Location(Mocks.WORLD, 0, 65, z)) < 2);
        }
    }

    @Test
    void aRoofStopsIt() {
        b.zombie(0, 64, 30);
        b.w.port().walls.add(new BoundingBox(-5, 72, 25, 5, 73, 35));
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
