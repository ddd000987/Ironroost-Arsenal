package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.platform.OrderMark;
import tw.sunlittown.turrets.testkit.FakeVisuals;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** What a drone's owner sees of the order they gave it. */
class OrderMarkTest {

    @TempDir
    Path dir;

    private DroneWorld w;
    private Mocks.TestPlayer ann;
    private FakeVisuals seen;

    private ActiveDrone start(String type, boolean pack) {
        w = new DroneWorld(dir);
        ann = w.join("Ann");
        w.unlock(ann, type);
        seen = w.platform.visuals;
        seen.seesMarks = pack;
        return w.summon(ann, type);
    }

    private FakeVisuals.Mark next() {
        seen.marks.clear();
        seen.shots.clear();
        w.tick();
        return seen.marks.isEmpty() ? null : seen.marks.getLast();
    }

    @Test
    void anArrowIsOverTheHeadOfWhomItIsLockedOntoUntilItIsCalledBack() {
        start("machine_gun", true);
        Zombie z = w.zombie(8, 64, 0);
        when(z.getHeight()).thenReturn(1.95);
        assertTrue(w.drones().control().lock(ann.player, z).ok());
        FakeVisuals.Mark m = next();
        assertEquals(OrderMark.HARM, m.kind());
        assertEquals(ann.player.getUniqueId(), m.viewer());
        assertEquals(z.getLocation().getY() + 1.95 + 0.62, m.tip().getY(), 1e-6);
        assertFalse(seen.shots.stream().anyMatch(s -> s.particle().equals("SMALL_FLAME")), "no ring as well");
        w.drones().control().recall(ann.player);
        assertNull(next());
    }

    @Test
    void whoeverIsHealedOrShieldedHasAMarkOfItsOwn() {
        for (var kind : List.of(OrderMark.HEAL, OrderMark.SHIELD)) {
            start(kind == OrderMark.HEAL ? "healing" : "shield_generator", true);
            assertTrue(w.drones().control().lock(ann.player, w.zombie(6, 64, 0)).ok());
            assertEquals(kind, next().kind());
        }
    }

    @Test
    void thePlaceIsMarkedUntilALittleAfterTheDroneGotThere() {
        ActiveDrone a = start("machine_gun", true);
        Location place = a.body().location().clone().add(6, -1, 0);
        seen.shots.clear();
        assertTrue(w.drones().control().send(ann.player, place, new Vector(0, 1, 0)).ok());
        assertTrue(seen.shots.isEmpty(), "no dots as well");
        assertEquals(place.getY() + 0.45, next().tip().getY(), 1e-6);
        int ticks = 0;
        while (a.body().location().distance(a.post()) >= 1) {
            assertNotNull(next());
            assertTrue(++ticks < 400, "it gets there");
        }
        w.ticks(30);
        assertNotNull(next());
        w.ticks(20);
        assertNull(next());
        assertEquals(ActiveDrone.Mode.PARK, a.mode(), "it stays there all the same");
    }

    @Test
    void withoutThePackThereAreDots() {
        ActiveDrone a = start("machine_gun", false);
        w.drones().control().send(ann.player, a.body().location().clone().add(3, -1, 0), new Vector(0, 1, 0));
        assertEquals(12, seen.shots.stream().filter(s -> s.particle().equals("END_ROD")).count());
        w.drones().control().lock(ann.player, w.zombie(8, 64, 0));
        seen.shots.clear();
        w.ticks(3);
        assertEquals(2, seen.shots.stream().filter(s -> s.particle().equals("SMALL_FLAME")).count());
    }
}
