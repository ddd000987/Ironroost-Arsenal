package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** The light of muzzle flashes: who sees it, how often it blinks, and that the real block is always shown again. */
class MuzzleLightsTest {

    private final World world = mock(World.class);
    private final Map<List<Integer>, Block> blocks = new HashMap<>();
    private final BlockData lamp = mock(BlockData.class);
    private final BlockData air = mock(BlockData.class);
    private final List<Integer> levels = new ArrayList<>();
    /** What the near player was told, in order: "on x y z" or "off x y z". */
    private final List<String> told = new ArrayList<>();
    private final UUID gun = UUID.randomUUID();
    private int now = 100;
    private int daylight;
    private Player near, far;
    private final MuzzleLights lights = new MuzzleLights(() -> now, level -> {
        levels.add(level);
        return lamp;
    });

    @BeforeEach
    void world() {
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(i -> block(i.getArgument(0), i.getArgument(1), i.getArgument(2)));
        near = player(5);
        far = player(60);
        when(world.getPlayers()).thenReturn(List.of(near, far));
        doAnswer(i -> {
            Location at = i.getArgument(0);
            told.add((i.getArgument(1) == lamp ? "on " : "off ") + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ());
            return null;
        }).when(near).sendBlockChange(any(Location.class), any(BlockData.class));
    }

    private Player player(double x) {
        Player p = mock(Player.class);
        when(p.getLocation()).thenReturn(new Location(world, x, 64, 0));
        when(p.getWorld()).thenReturn(world);
        when(p.isOnline()).thenReturn(true);
        return p;
    }

    private Block block(int x, int y, int z) {
        return blocks.computeIfAbsent(List.of(x, y, z), k -> {
            Block b = mock(Block.class);
            when(b.isEmpty()).thenReturn(true);
            when(b.getWorld()).thenReturn(world);
            when(b.getX()).thenReturn(x);
            when(b.getZ()).thenReturn(z);
            when(b.getLocation()).thenAnswer(i -> new Location(world, x, y, z));
            when(b.getBlockData()).thenReturn(air);
            when(b.getLightLevel()).thenAnswer(i -> (byte) daylight);
            return b;
        });
    }

    private Location at(double x) {
        return new Location(world, x, 65.5, 0.5);
    }

    private void mode(Visuals.LightMode mode) {
        lights.style(new Visuals.LightStyle(mode, 32, 24));
    }

    /** A gun that fires every {@code pause} ticks, for this many ticks. */
    private void fire(int pause, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (i % pause == 0) {
                lights.shot(gun, at(0.5), 9, pause);
            }
            now++;
            lights.tick();
        }
    }

    private long on() {
        return told.stream().filter(t -> t.startsWith("on")).count();
    }

    @Test
    void aShotLightsItsMuzzleForThoseNearAndTheRealBlockComesBack() {
        mode(Visuals.LightMode.PULSE);
        lights.shot(gun, at(0.5), 15, 0);
        assertEquals(List.of(15), levels);
        assertEquals(List.of("on 0 65 0"), told);
        verify(far, never()).sendBlockChange(any(Location.class), any(BlockData.class));
        now++;
        lights.tick();
        assertTrue(lights.busy());
        now++;
        lights.tick();
        assertEquals(List.of("on 0 65 0", "off 0 65 0"), told);
        assertFalse(lights.busy());
        verify(near).sendBlockChange(any(Location.class), same(air));
    }

    @Test
    void aFastGunBlinksAboutThreeTimesASecondAndASlowOneWithEveryShot() {
        mode(Visuals.LightMode.PULSE);
        fire(2, 200);
        assertTrue(on() >= 20 && on() <= 30, "in ten seconds: " + on());
        told.clear();
        now += 20;
        fire(8, 80);
        assertEquals(10, on());
    }

    @Test
    void theOtherWaysToLight() {
        mode(Visuals.LightMode.EVERY_SHOT);
        fire(2, 20);
        assertEquals(10, on());
        told.clear();
        mode(Visuals.LightMode.NONE);
        fire(2, 20);
        assertEquals(List.of(), told);
    }

    private void rest(int ticks) {
        for (int i = 0; i < ticks; i++) {
            now++;
            lights.tick();
        }
    }

    @Test
    void aGunThatKeepsFiringIsLitAllTheTime() {
        for (int pause : new int[]{2, 4}) {
            fire(pause, 200);
            assertEquals(List.of("on 0 65 0"), told, "a shot every " + pause + " ticks");
            rest(1); // the tick the next shot would have come was the last one
            assertEquals(List.of("on 0 65 0", "off 0 65 0"), told);
            told.clear();
        }
        for (int pause : new int[]{8, 12, 70}) { // the rapid turret at its fastest and slowest, the siege turret
            fire(pause, pause * 3);
            assertEquals(3, on(), "a gun with a shot every " + pause + " ticks flashes");
            assertEquals(6, told.size());
            told.clear();
        }
        assertFalse(lights.busy());
    }

    @Test
    void whoeverComesNearAGunThatKeepsFiringSeesItsLightToo() {
        fire(2, 30);
        verify(far, never()).sendBlockChange(any(Location.class), any(BlockData.class));
        when(far.getLocation()).thenReturn(new Location(world, 8, 64, 0));
        when(near.getLocation()).thenReturn(new Location(world, 90, 64, 0));
        fire(2, 30);
        verify(far, times(1)).sendBlockChange(any(Location.class), same(lamp));
        assertEquals(List.of("on 0 65 0", "off 0 65 0"), told, "and who left no longer does");
        rest(30);
        verify(far, times(1)).sendBlockChange(any(Location.class), same(air));
        assertEquals(2, told.size());
    }

    @Test
    void thereIsNoneWhereItIsBrightOrWithoutALevel() {
        lights.shot(gun, at(0.5), 0, 0);
        daylight = 8;
        lights.shot(gun, at(0.5), 9, 0);
        assertEquals(List.of(), told);
        lights.shot(gun, at(0.5), 15, 0);
        assertEquals(1, told.size(), "a big gun is still brighter");
    }

    @Test
    void gunsSideBySideShareALightUnlessTheOtherIsBrighter() {
        mode(Visuals.LightMode.PULSE);
        lights.shot(gun, at(0.5), 9, 0);
        lights.shot(UUID.randomUUID(), at(2.5), 9, 0);
        assertEquals(1, on());
        lights.shot(UUID.randomUUID(), at(0.5), 15, 0);
        assertEquals(List.of("on 0 65 0", "on 0 65 0"), told);
        now += 2;
        lights.tick();
        assertEquals(3, told.size(), "the two in one block end as one");
        lights.shot(UUID.randomUUID(), at(20.5), 9, 0);
        assertEquals("on 20 65 0", told.getLast());
    }

    @Test
    void aMuzzleInsideABlockLightsTheAirNextToIt() {
        when(block(0, 65, 0).isEmpty()).thenReturn(false);
        lights.shot(gun, at(0.5), 9, 0);
        assertEquals(List.of("on 0 66 0"), told);
        clearInvocations(near);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(false);
        lights.shot(UUID.randomUUID(), at(30.5), 9, 0);
        assertEquals(1, told.size(), "no land is loaded for a light");
    }

    @Test
    void clearingPutsAllOutButNotForThoseWhoLeft() {
        lights.shot(gun, at(0.5), 9, 0);
        when(near.isOnline()).thenReturn(false);
        lights.clear();
        assertFalse(lights.busy());
        assertEquals(1, told.size());
    }

    @Test
    void onlySoManyAtOnce() {
        lights.style(new Visuals.LightStyle(Visuals.LightMode.PULSE, 32, 2));
        for (int i = 0; i < 5; i++) {
            lights.shot(UUID.randomUUID(), at(i * 5 + 0.5), 9, 0);
        }
        assertEquals(2, on());
    }
}
