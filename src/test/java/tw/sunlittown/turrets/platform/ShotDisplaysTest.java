package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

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

/** The empty cases and bullets seen around a gun: who sees them, how many there are, and that all of them go again. */
class ShotDisplaysTest {

    private final World world = mock(World.class);
    private final List<ItemDisplay> made = new ArrayList<>();
    private final Set<ItemDisplay> gone = new HashSet<>();
    private final List<String> marks = new ArrayList<>();
    private final List<Player> shownTo = new ArrayList<>();
    private final Set<Player> pack = new HashSet<>();
    private final UUID gun = UUID.randomUUID();
    private int now;
    private Player near;
    private final ShotDisplays shots = new ShotDisplays(mark -> {
        marks.add(mark);
        return mock(ItemStack.class);
    }, pack::contains, (p, d) -> shownTo.add(p), () -> now, new SplittableRandom(4));

    private Player player(double x, boolean hasPack) {
        Player p = mock(Player.class);
        when(p.getLocation()).thenReturn(new Location(world, x, 64, 0));
        if (hasPack) {
            pack.add(p);
        }
        return p;
    }

    @BeforeEach
    void world() {
        near = player(5, true);
        List<Player> all = List.of(near, player(5, false), player(60, true));
        when(world.getPlayers()).thenReturn(all);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(Consumer.class))).thenAnswer(i -> {
            ItemDisplay d = mock(ItemDisplay.class);
            when(d.isValid()).thenAnswer(x -> !gone.contains(d));
            doAnswer(x -> gone.add(d)).when(d).remove();
            i.getArgument(2, Consumer.class).accept(d);
            made.add(d);
            return d;
        });
    }

    private Location at(double x, double y, double z) {
        return new Location(world, x, y, z);
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            now++;
            shots.tick();
        }
    }

    @Test
    void onlyPlayersNearItWithThePackSeeACase() {
        shots.casing(gun, Casing.LIGHT, at(0, 65, 0).setDirection(new Vector(1, 0, 0)));
        assertEquals(List.of("ironroost:projectile/casing_light"), marks);
        verify(made.getFirst()).setVisibleByDefault(false);
        verify(made.getFirst()).setPersistent(false);
        assertEquals(List.of(near), shownTo);
        pack.clear();
        shots.casing(gun, Casing.LIGHT, at(0, 65, 0));
        assertEquals(1, made.size(), "nobody would see it, so there is none");
    }

    @Test
    void aCaseFliesOutFallsAndIsGone() {
        shots.casing(gun, Casing.RIFLE, at(0, 65, 0).setDirection(new Vector(1, 0, 0)));
        shots.tick();
        verify(made.getFirst(), times(1)).setTransformation(any()); // the tick it appeared it stays where it starts
        ticks(Casing.RIFLE.life());
        assertTrue(shots.busy());
        ArgumentCaptor<Transformation> poses = ArgumentCaptor.forClass(Transformation.class);
        verify(made.getFirst(), times(1 + Casing.RIFLE.life() / ShotDisplays.STEP)).setTransformation(poses.capture());
        List<Vector3f> way = poses.getAllValues().stream().map(Transformation::getTranslation).toList();
        assertEquals(0, way.getFirst().length(), 1e-6);
        assertTrue(way.get(1).y > 0, "up first");
        for (int i = 1; i < way.size(); i++) {
            assertTrue(way.get(i).x > way.get(i - 1).x, "always outwards");
        }
        assertTrue(way.getLast().y < -1.8, "it reaches the ground from a turret: " + way.getLast());
        ticks(1);
        assertFalse(shots.busy());
        assertEquals(1, gone.size());
    }

    @Test
    void theGameNeverTurnsACaseTheShortWayBack() {
        for (Casing c : Casing.values()) {
            assertTrue(c.spin() * ShotDisplays.STEP < 180, c.name());
            assertEquals(0, c.life() % ShotDisplays.STEP, c.name());
        }
    }

    @Test
    void casesAreLimitedForOneGunAndForTheServer() {
        shots.style(new Visuals.ShotStyle(true, 2, 1, 3, 32));
        for (int i = 0; i < 5; i++) {
            shots.casing(gun, Casing.RIFLE, at(0, 65, 0));
        }
        assertEquals(2, made.size());
        shots.casing(UUID.randomUUID(), Casing.RIFLE, at(0, 65, 0));
        shots.casing(UUID.randomUUID(), Casing.RIFLE, at(0, 65, 0));
        shots.bullet(gun, at(0, 65, 0), at(10, 65, 0));
        assertEquals(3, made.size());
        ticks(30);
        assertFalse(shots.busy());
        shots.casing(gun, Casing.RIFLE, at(0, 65, 0));
        assertEquals(4, made.size(), "there is room again");
        shots.style(Visuals.ShotStyle.NONE);
        shots.casing(UUID.randomUUID(), Casing.RIFLE, at(0, 65, 0));
        shots.bullet(gun, at(0, 65, 0), at(10, 65, 0));
        assertEquals(4, made.size(), "switched off");
    }

    @Test
    void oneShotInThreeIsSeenAsABulletThatFliesToTheTarget() {
        UUID other = UUID.randomUUID();
        for (int i = 0; i < 7; i++) {
            shots.bullet(gun, at(0, 65, 0), at(14, 65, 0));
            if (i < 2) {
                shots.bullet(other, at(0, 65, 0), at(14, 65, 0));
            }
        }
        assertEquals(List.of(ShotDisplays.BULLET, ShotDisplays.BULLET), marks, "each gun counts its own shots");
        ItemDisplay bullet = made.getFirst();
        ticks(1);
        verify(bullet).setTeleportDuration(4);
        ArgumentCaptor<Location> end = ArgumentCaptor.forClass(Location.class);
        verify(bullet).teleport(end.capture());
        assertEquals(14, end.getValue().getX(), 1e-6);
        assertEquals(1, end.getValue().getDirection().getX(), 1e-6, "nose first");
        ticks(4);
        assertFalse(shots.busy());
        assertEquals(2, gone.size());
    }

    @Test
    void clearingTakesAwayEverythingInTheAir() {
        shots.casing(gun, Casing.HEAVY, at(0, 65, 0));
        shots.style(new Visuals.ShotStyle(true, 8, 1, 120, 32));
        shots.bullet(gun, at(0, 65, 0), at(10, 65, 0));
        shots.clear();
        assertEquals(2, gone.size());
        assertFalse(shots.busy());
    }
}
