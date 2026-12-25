package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Units standing together share one look at what is around them, and each still gets just what is around it. */
class NearbyCreaturesTest {

    final World world = mock(World.class);
    final List<LivingEntity> all = new ArrayList<>();
    int searches;
    final NearbyCreatures creatures = new NearbyCreatures((w, x, y, z, r) -> {
        searches++;
        return w == world ? all.stream().filter(e -> touches(e, x, y, z, r)).toList() : List.of();
    });

    static boolean touches(LivingEntity e, double x, double y, double z, double r) {
        return Math.abs(e.getX() - x) < r + 0.3 && Math.abs(e.getZ() - z) < r + 0.3 && e.getY() < y + r && e.getY() + 1.8 > y - r;
    }

    LivingEntity mob(double x, double y, double z) {
        LivingEntity e = mock(LivingEntity.class);
        when(e.getX()).thenReturn(x);
        when(e.getY()).thenReturn(y);
        when(e.getZ()).thenReturn(z);
        when(e.getWidth()).thenReturn(0.6);
        when(e.getHeight()).thenReturn(1.8);
        when(e.isValid()).thenReturn(true);
        when(e.getWorld()).thenReturn(world);
        all.add(e);
        return e;
    }

    Location at(double x, double y, double z) {
        return new Location(world, x, y, z);
    }

    @Test
    void aFieldOfTurretsLooksAFewTimesAndEachGetsWhatIsAroundIt() {
        Random r = new Random(3);
        for (int i = 0; i < 80; i++) {
            mob(r.nextDouble() * 120 - 60, 60 + r.nextDouble() * 50, r.nextDouble() * 120 - 60);
        }
        for (int i = 0; i < 100; i++) {
            double x = i % 10 * 3, z = i / 10 * 3, reach = 20 + i % 3 * 10;
            assertEquals(all.stream().filter(e -> touches(e, x, 65, z, reach)).toList(),
                    List.copyOf(creatures.around(at(x, 65, z), reach, 1)), "turret " + i);
        }
        assertTrue(searches < 15, "searches: " + searches);
    }

    @Test
    void aLookLastsAFewTicks() {
        assertTrue(creatures.around(at(0, 64, 0), 20, 1).isEmpty());
        LivingEntity late = mob(5, 64, 5);
        assertTrue(creatures.around(at(0, 64, 0), 20, NearbyCreatures.TICKS).isEmpty());
        assertEquals(1, searches);
        assertEquals(List.of(late), List.copyOf(creatures.around(at(0, 64, 0), 20, 1 + NearbyCreatures.TICKS)));
    }

    @Test
    void whoIsInReachIsToldByWhereTheyAreNow() {
        LivingEntity runner = mob(30, 64, 0);
        creatures.around(at(0, 64, 0), 20, 1);
        assertTrue(creatures.around(at(1, 64, 0), 20, 1).isEmpty(), "found by the wider look, but too far away");
        when(runner.getX()).thenReturn(15.0);
        assertEquals(List.of(runner), List.copyOf(creatures.around(at(2, 64, 0), 20, 3)));
        assertEquals(2, searches);
    }

    @Test
    void oneThatDiedOrWentToAnotherWorldInThisTickIsLeftOut() {
        LivingEntity dead = mob(5, 64, 5), gone = mob(6, 64, 5), here = mob(7, 64, 5);
        creatures.around(at(0, 64, 0), 20, 1);
        when(dead.isValid()).thenReturn(false);
        World other = mock(World.class);
        when(gone.getWorld()).thenReturn(other);
        assertEquals(List.of(here), List.copyOf(creatures.around(at(0, 64, 0), 20, 1)));
    }

    @Test
    void unitsFarApartOrInOtherWorldsAndBlastsLookOnTheirOwn() {
        LivingEntity near = mob(5, 64, 5), far = mob(500, 64, 5);
        assertEquals(List.of(near), List.copyOf(creatures.around(at(0, 64, 0), 20, 1)));
        assertEquals(List.of(far), List.copyOf(creatures.around(at(500, 64, 0), 20, 1)));
        assertTrue(creatures.around(new Location(mock(World.class), 0, 64, 0), 20, 1).isEmpty());
        assertEquals(3, searches);
        LivingEntity spawned = mob(1, 64, 1);
        assertEquals(List.of(spawned), List.copyOf(creatures.around(at(0, 64, 0), 3, 1)), "a blast sees one that just came");
        assertFalse(creatures.isEmpty());
        creatures.clear();
        assertTrue(creatures.isEmpty());
    }
}
