package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** The beam, the ring and the plus signs of healing: who sees them, and that all of them go again. */
class HealDisplaysTest {

    private final World world = mock(World.class);
    private final List<ItemDisplay> made = new ArrayList<>();
    private final Set<ItemDisplay> gone = new HashSet<>();
    private final List<String> marks = new ArrayList<>();
    private final List<Player> shownTo = new ArrayList<>();
    private final Set<Player> pack = new HashSet<>();
    private final UUID unit = UUID.randomUUID(), patient = UUID.randomUUID();
    private final Player with = player(), without = player();
    private int now;
    private final HealDisplays heals = new HealDisplays(mark -> {
        marks.add(mark);
        return mock(ItemStack.class);
    }, pack::contains, (p, d) -> shownTo.add(p), () -> now, new SplittableRandom(4));

    private static Player player() {
        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        return p;
    }

    @BeforeEach
    void world() {
        pack.add(with);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(Consumer.class))).thenAnswer(i -> {
            ItemDisplay d = mock(ItemDisplay.class);
            when(d.isValid()).thenAnswer(x -> !gone.contains(d));
            doAnswer(x -> gone.add(d)).when(d).remove();
            i.getArgument(2, Consumer.class).accept(d);
            made.add(d);
            return d;
        });
    }

    private Location at(double x) {
        return new Location(world, x, 64, 0);
    }

    @Test
    void aBeamIsOneDisplayThatMovesAlongAndGoesOnceItIsNotShownAnyMore() {
        for (int i = 0; i < 20; i++) {
            now++;
            assertEquals(List.of(without), heals.beam(unit, patient, at(0), at(6 + i * 0.1), List.of(with, without)));
            heals.tick();
        }
        assertEquals(1, made.size());
        assertEquals(List.of(with), shownTo, "once");
        verify(made.getFirst(), times(19)).teleport(any(Location.class));
        now += 2;
        heals.tick();
        assertEquals(1, gone.size());
        assertFalse(heals.busy());
    }

    @Test
    void withoutThePackThereIsNothingToShow() {
        assertEquals(List.of(without), heals.beam(unit, patient, at(0), at(6), List.of(without)));
        assertEquals(List.of(without), heals.ring(unit, patient, at(6), 2.5, true, List.of(without)));
        assertFalse(heals.busy());
    }

    @Test
    void signsRiseFromWhoeverIsHealedAFewAtATimeAndAllGo() {
        for (int i = 0; i < 200; i++) {
            now++;
            heals.ring(unit, patient, at(6), 2.5, i < 150, List.of(with));
            heals.tick();
            assertTrue(made.size() - gone.size() <= 5, "a ring and four signs: " + (made.size() - gone.size()));
        }
        assertEquals(1 + 10, made.size(), "one sign every 16 ticks while somebody is healed");
        assertEquals(1, made.size() - gone.size(), "only the ring is left");
        heals.clear();
        assertEquals(made.size(), gone.size());
    }

    @Test
    void thereIsALimitAndWhoeverSeesNoBeamIsTold() {
        for (int i = 0; i < HealDisplays.MOST; i++) {
            assertEquals(List.of(), heals.beam(UUID.randomUUID(), patient, at(0), at(6), List.of(with)));
        }
        assertEquals(List.of(with), heals.beam(unit, patient, at(0), at(6), List.of(with)));
    }

    @Test
    void inAPilotsViewItRunsFromBelowToJustShortOfTheCrosshair() {
        for (float pitch : new float[] {0, 50, -80}) {
            var pose = HealDisplays.viewed(pitch, 10, 0.1);
            Vector3f half = new Vector3f(0, 0, 0.5f).mul(pose.getScale()).rotate(pose.getLeftRotation());
            Vector3f middle = pose.getTranslation().sub(ShotDisplays.up(pitch, 0.1), new Vector3f());
            Vector3f start = middle.sub(half, new Vector3f()), end = middle.add(half, new Vector3f());
            assertEquals(0, start.distance(0, -0.34f, -0.75f), 1e-4, "" + start);
            assertEquals(0.4, end.distance(0, 0, -10), 1e-3, "" + end);
            assertTrue(end.y < 0, "never over the crosshair");
        }
        assertTrue(HealDisplays.viewed(0, 0.1, 0.1).getScale().z > 0.2, "also right in front of a wall");
    }
}
