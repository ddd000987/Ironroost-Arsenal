package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

/**
 * The light of muzzle flashes. The players near one are told that the air at the muzzle is the game's invisible light
 * block, and a moment later that it is air again: their games light up what is around it, and the world itself is never
 * changed. Every change makes a game redraw the land the light reaches, so a light stays on between the shots of a fast gun,
 * guns side by side share one, and there is none where it would hardly be seen. {@link #tick()} runs every tick while
 * {@link #busy()}. Main thread only.
 */
final class MuzzleLights {

    /** Ticks a light stays on. */
    static final int ON = 2;
    /** A gun with at most this many ticks between its shots is lit all the time with {@link Visuals.LightMode#STEADY}. */
    static final int FAST = 5;
    /** Ticks between two looks at who is near a light that stays on. */
    static final int LOOK = 20;
    /** Ticks from one light of a gun to its next with {@link Visuals.LightMode#PULSE}. */
    static final int PULSE = 7;
    /** A light this near (blocks) that is at least as bright does for another gun too. */
    static final double SHARED = 3;
    /** How much brighter than the place itself a light must be. */
    static final int BRIGHTER = 2;

    /** Where a light may be when the muzzle itself is inside something, from the muzzle's block. */
    private static final int[][] PLACES = {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}};

    private final class Lit {
        final Block block;
        final int level;
        final List<Player> viewers;
        int until;
        private int looked;

        Lit(Block block, int level, List<Player> viewers, int now, int until) {
            this.block = block;
            this.level = level;
            this.viewers = viewers;
            this.until = until;
            this.looked = now;
        }

        void show(BlockData data) {
            show(viewers, data);
        }

        private void show(List<Player> players, BlockData data) {
            Location at = block.getLocation();
            for (Player p : players) {
                if (p.isOnline() && block.getWorld().equals(p.getWorld())) {
                    p.sendBlockChange(at, data);
                }
            }
        }

        /** Stays on longer. Those who came near since see it too, and those who left no longer do. */
        void keep(int now, int until) {
            this.until = Math.max(this.until, until);
            if (now - looked < LOOK || !loaded(block.getWorld(), block.getX(), block.getZ())) {
                return;
            }
            looked = now;
            List<Player> near = near(block.getLocation().add(0.5, 0.5, 0.5));
            List<Player> left = new ArrayList<>(viewers);
            left.removeAll(near);
            show(left, block.getBlockData());
            List<Player> came = new ArrayList<>(near);
            came.removeAll(viewers);
            if (block.isEmpty()) {
                show(came, light.apply(level));
            }
            viewers.clear();
            viewers.addAll(near);
        }

        /** What is really there. */
        void end() {
            if (loaded(block.getWorld(), block.getX(), block.getZ())) {
                show(block.getBlockData());
            }
        }
    }

    private final IntSupplier clock;
    private final IntFunction<BlockData> light;
    private final List<Lit> lit = new ArrayList<>();
    /** The tick of each shooter's last light. */
    private final Map<UUID, Integer> last = new HashMap<>();
    private Visuals.LightStyle style = Visuals.LightStyle.DEFAULT;

    /** {@code clock}: the server's tick. {@code light}: the light block of a level. */
    MuzzleLights(IntSupplier clock, IntFunction<BlockData> light) {
        this.clock = clock;
        this.light = light;
    }

    void style(Visuals.LightStyle style) {
        this.style = style;
    }

    /** {@code pause}: ticks to the shooter's next shot if it goes on firing; 0 for one that fires shot by shot. */
    void shot(UUID shooter, Location at, int level, int pause) {
        if (style.mode() == Visuals.LightMode.NONE || level <= 0 || at.getWorld() == null) {
            return;
        }
        int now = clock.getAsInt();
        Integer before = last.get(shooter);
        if (style.mode() == Visuals.LightMode.PULSE && before != null && now - before < PULSE) {
            return;
        }
        int until = now + switch (style.mode()) {
            case STEADY -> pause > 0 && pause <= FAST ? pause + 1 : ON; // out as soon as the next one is missing
            case EVERY_SHOT -> 1;
            default -> ON;
        };
        for (Lit l : lit) {
            if (l.level >= level && l.block.getWorld().equals(at.getWorld())
                    && l.block.getLocation().add(0.5, 0.5, 0.5).distanceSquared(at) <= SHARED * SHARED) {
                if (style.mode() == Visuals.LightMode.STEADY) {
                    l.keep(now, until);
                }
                remember(shooter, now);
                return;
            }
        }
        if (lit.size() >= style.most()) {
            return;
        }
        Block block = air(at);
        if (block == null || block.getLightLevel() + BRIGHTER > level) {
            return;
        }
        List<Player> viewers = near(at);
        // a weaker light in the same block gives way to this one, and ends with it
        for (Lit l : List.copyOf(lit)) {
            if (l.block.equals(block)) {
                l.viewers.stream().filter(p -> !viewers.contains(p)).forEach(viewers::add);
                lit.remove(l);
            }
        }
        if (viewers.isEmpty()) {
            return;
        }
        Lit made = new Lit(block, level, viewers, now, until);
        lit.add(made);
        made.show(light.apply(level));
        remember(shooter, now);
    }

    private void remember(UUID shooter, int now) {
        if (last.size() >= 512) {
            last.values().removeIf(tick -> now - tick >= PULSE);
        }
        last.put(shooter, now);
    }

    /** The players near enough to see a light there. */
    private List<Player> near(Location at) {
        List<Player> found = new ArrayList<>();
        for (Player p : at.getWorld().getPlayers()) {
            Location eyes = p.getLocation();
            if (eyes != null && at.getWorld().equals(eyes.getWorld())
                    && eyes.distanceSquared(at) <= style.viewDistance() * style.viewDistance()) {
                found.add(p);
            }
        }
        return found;
    }

    /** The block of air at a muzzle or next to it, or null. */
    private static Block air(Location at) {
        World world = at.getWorld();
        for (int[] d : PLACES) {
            int x = at.getBlockX() + d[0], z = at.getBlockZ() + d[2];
            if (loaded(world, x, z)) {
                Block block = world.getBlockAt(x, at.getBlockY() + d[1], z);
                if (block.isEmpty()) {
                    return block;
                }
            }
        }
        return null;
    }

    private static boolean loaded(World world, int x, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4);
    }

    boolean busy() {
        return !lit.isEmpty();
    }

    void tick() {
        int now = clock.getAsInt();
        lit.removeIf(l -> {
            boolean over = now >= l.until;
            if (over) {
                l.end();
            }
            return over;
        });
    }

    /** Puts out all of them. */
    void clear() {
        lit.forEach(Lit::end);
        lit.clear();
    }
}
