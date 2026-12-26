package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** The mark over whom or where a drone was sent: one arrow and one block for each player, which follow and go again. */
class OrderMarksTest {

    private final World world = mock(World.class);
    private final List<ItemDisplay> made = new ArrayList<>();
    private final Set<ItemDisplay> gone = new HashSet<>();
    private final List<String> items = new ArrayList<>();
    private final List<Player> shownTo = new ArrayList<>();
    private final Player ann = mock(Player.class);
    private boolean pack = true;
    private int now;
    private final OrderMarks marks = new OrderMarks(mark -> {
        items.add(mark);
        return mock(ItemStack.class);
    }, p -> pack, (p, d) -> shownTo.add(p), () -> now);

    @BeforeEach
    void world() {
        when(ann.getUniqueId()).thenReturn(UUID.randomUUID());
        when(ann.getEyeLocation()).thenReturn(at(0));
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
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

    private static Transformation last(ItemDisplay d) {
        ArgumentCaptor<Transformation> all = ArgumentCaptor.forClass(Transformation.class);
        verify(d, atLeastOnce()).setTransformation(all.capture());
        return all.getValue();
    }

    @Test
    void whatAGunIsLockedOntoHasItsOwnMarkBesideTheDrones() {
        now++;
        marks.show(ann, at(5), OrderMark.HARM);
        marks.show(ann, at(30), OrderMark.LOCK);
        assertEquals(List.of("ironroost:projectile/mark_harm", "ironroost:projectile/mark_block",
                "ironroost:projectile/mark_harm", "ironroost:projectile/mark_block"), items);
        assertTrue(gone.isEmpty());
    }

    @Test
    void itFollowsItsTargetSeenByItsOwnerOnlyAndGoesOnceItIsNotShownAnyMore() {
        for (int i = 0; i < 30; i++) {
            now++;
            assertTrue(marks.show(ann, at(5 + i * 0.2), OrderMark.HARM));
            marks.tick();
        }
        assertEquals(List.of("ironroost:projectile/mark_harm", "ironroost:projectile/mark_block"), items, "once");
        assertEquals(List.of(ann, ann), shownTo);
        for (ItemDisplay d : made) {
            verify(d).setVisibleByDefault(false);
            verify(d, times(29)).teleport(any(Location.class));
        }
        verify(made.getFirst()).setBillboard(Display.Billboard.VERTICAL);
        verify(made.getLast()).setBillboard(Display.Billboard.FIXED);
        now += 2;
        marks.tick();
        assertEquals(2, gone.size());
        assertFalse(marks.busy());
    }

    @Test
    void anotherOrderIsAnotherMark() {
        marks.show(ann, at(5), OrderMark.HARM);
        marks.show(ann, at(5), OrderMark.HEAL);
        assertEquals(2, gone.size(), "another kind");
        marks.show(ann, at(15), OrderMark.HEAL);
        assertEquals(4, gone.size(), "it doesn't glide from one target to the next");
        assertEquals(6, made.size());
        marks.clear();
        assertEquals(6, gone.size());
    }

    @Test
    void farAwayItLooksNoSmaller() {
        marks.show(ann, at(5), OrderMark.HARM);
        float near = last(made.getFirst()).getScale().x;
        marks.show(ann, at(85), OrderMark.HARM);
        assertEquals(near * 10, last(made.get(2)).getScale().x, 1e-3);
    }

    @Test
    void theTipIsOverTheTargetWhateverItsSizeAndStep() {
        for (int step = 0; step < 8; step++) {
            for (float size : new float[] {1, 10}) {
                Transformation arrow = OrderMarks.arrow(step, size), block = OrderMarks.block(step, size);
                assertTrue(arrow.getTranslation().y - arrow.getScale().y * 0.41f > -1e-4);
                assertTrue(block.getTranslation().y - block.getScale().y / 2 > -1e-4);
            }
        }
    }

    @Test
    void withoutThePackOrTheChunkThereIsNothing() {
        pack = false;
        assertFalse(marks.show(ann, at(5), OrderMark.HARM));
        pack = true;
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(false);
        assertFalse(marks.show(ann, at(5), OrderMark.HARM));
        assertFalse(marks.busy());
    }
}
