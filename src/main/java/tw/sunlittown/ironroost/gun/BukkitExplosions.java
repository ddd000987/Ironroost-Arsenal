package tw.sunlittown.ironroost.gun;

import org.bukkit.Bukkit;
import org.bukkit.ExplosionResult;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.explode.BlockInfo;
import tw.sunlittown.ironroost.gun.explode.BlockSpot;
import tw.sunlittown.ironroost.gun.explode.ExplosionWorld;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Explosions on a real server: reading blocks and entities, the explode event for other plugins, and breaking
 * and putting back blocks. Main thread only.
 */
final class BukkitExplosions implements ExplosionWorld {

    /** Entities reached although they'd be passed through otherwise: Ironroost-Arsenal's drone bodies. */
    private java.util.function.Predicate<Entity> alsoHit = e -> false;

    void alsoHit(java.util.function.Predicate<Entity> alsoHit) {
        this.alsoHit = alsoHit == null ? e -> false : alsoHit;
    }

    /** What a broken block was, to be put back. */
    record Snapshot(BlockState state) {
    }

    /** A block players can't break in survival (its hardness is below 0) is never broken by a gun. */
    static boolean unbreakable(Material m) {
        return m.getHardness() < 0;
    }

    @Override
    public BlockInfo block(World world, int x, int y, int z) {
        if (world == null || y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return BlockInfo.AIR;
        }
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return BlockInfo.UNLOADED; // never load a chunk from disk for an explosion
        }
        Block b = world.getBlockAt(x, y, z);
        Material m = b.getType();
        if (m.isAir()) {
            return BlockInfo.AIR;
        }
        boolean kept = unbreakable(m);
        if (!kept) {
            BlockState s = b.getState(false);
            kept = s instanceof InventoryHolder || s instanceof TileState; // contents or data that may not come back whole
        }
        return new BlockInfo(m.name(), m.getBlastResistance(), false, b.isLiquid(), m.isSolid() && m.isOccluding(), kept);
    }

    @Override
    public boolean blocked(World world, Vector a, Vector b) {
        return stopped(world, a, b, block -> true);
    }

    @Override
    public boolean hidden(World world, Vector a, Vector b) {
        return stopped(world, a, b, block -> !seeThrough(block.getType().name()));
    }

    /** The blocks the game looks through (their visual shape is empty): glass, panes, bars and grates. Leaves aren't. */
    static boolean seeThrough(String material) {
        return material.endsWith("GLASS") || material.endsWith("GLASS_PANE") || material.endsWith("_BARS")
                || material.endsWith("COPPER_GRATE") || material.equals("BARRIER");
    }

    private static boolean stopped(World world, Vector a, Vector b, java.util.function.Predicate<Block> counts) {
        if (world == null) {
            return false;
        }
        Vector d = b.clone().subtract(a);
        double len = d.length();
        if (len < 1e-6) {
            return false;
        }
        // stop just short of the target point, which lies on the entity's box and may touch the ground it stands on
        RayTraceResult r = world.rayTraceBlocks(a.toLocation(world), d.multiply(1 / len), Math.max(0, len - 0.05),
                FluidCollisionMode.NEVER, true, counts);
        return r != null && r.getHitBlock() != null;
    }

    @Override
    public List<LivingEntity> nearby(World world, Vector center, double reach) {
        List<LivingEntity> out = new ArrayList<>();
        if (world == null) {
            return out;
        }
        for (Entity e : world.getNearbyEntities(center.toLocation(world), reach, reach, reach)) {
            if (e instanceof LivingEntity l && BulletTracer.hittable(e, null, alsoHit)) {
                out.add(l);
            }
        }
        return out;
    }

    /** The server's explode event with the player as its cause, so protection plugins can take blocks out or cancel it. */
    static List<BlockSpot> explodeEvent(Player cause, World world, Vector origin, List<BlockSpot> blocks) {
        List<Block> list = new ArrayList<>(blocks.size());
        for (BlockSpot b : blocks) {
            list.add(world.getBlockAt(b.x(), b.y(), b.z()));
        }
        EntityExplodeEvent e = new EntityExplodeEvent(cause, origin.toLocation(world), list, 0f, ExplosionResult.DESTROY);
        Bukkit.getPluginManager().callEvent(e);
        if (e.isCancelled()) {
            return null;
        }
        Set<BlockSpot> wanted = new HashSet<>(blocks);
        List<BlockSpot> out = new ArrayList<>();
        for (Block b : e.blockList()) {
            BlockSpot s = new BlockSpot(b.getX(), b.getY(), b.getZ());
            if (wanted.contains(s) && b.getWorld().equals(world)) {
                out.add(s);
            }
        }
        return out;
    }

    /** A shrieker is a block with data, so its chunk knows it: no block has to be searched for. */
    static List<Location> silenceShriekers(Location around, double radius, java.util.function.Predicate<Location> allowed) {
        List<Location> changed = new ArrayList<>();
        World w = around.getWorld();
        for (int cx = (int) Math.floor(around.getX() - radius) >> 4; cx <= (int) Math.floor(around.getX() + radius) >> 4; cx++) {
            for (int cz = (int) Math.floor(around.getZ() - radius) >> 4; cz <= (int) Math.floor(around.getZ() + radius) >> 4; cz++) {
                if (!w.isChunkLoaded(cx, cz)) {
                    continue;
                }
                for (BlockState s : w.getChunkAt(cx, cz).getTileEntities(b -> b.getType() == Material.SCULK_SHRIEKER, false)) {
                    Block b = s.getBlock();
                    if (b.getLocation().add(0.5, 0.5, 0.5).distanceSquared(around) <= radius * radius
                            && b.getBlockData() instanceof org.bukkit.block.data.type.SculkShrieker data && data.isCanSummon()
                            && allowed.test(b.getLocation())) {
                        data.setCanSummon(false);
                        b.setBlockData(data, false);
                        changed.add(b.getLocation());
                    }
                }
            }
        }
        return changed;
    }

    static Object breakBlock(World world, BlockSpot at, boolean regenerate, boolean drop) {
        if (!world.isChunkLoaded(at.x() >> 4, at.z() >> 4)) {
            return null;
        }
        Block b = world.getBlockAt(at.x(), at.y(), at.z());
        Material m = b.getType();
        if (m.isAir() || b.isLiquid() || unbreakable(m)) {
            return null;
        }
        BlockState state = b.getState(); // a copy, kept to put the block back
        if (state instanceof InventoryHolder || state instanceof TileState) {
            return null; // never containers (their contents) or blocks with data
        }
        if (regenerate) {
            b.setType(Material.AIR, false); // no drops, and the neighbours stay as they are so it can come back exactly
        } else if (drop) {
            b.breakNaturally();
        } else {
            b.setType(Material.AIR, true);
        }
        return new Snapshot(state);
    }

    /**
     * Puts the block back only where the spot is still empty or holds flowing water or lava that ran into the crater
     * (no one's block, and no item): a block a player placed there meanwhile, or a water or lava source, is kept.
     */
    static boolean restore(Object broken) {
        if (!(broken instanceof Snapshot s)) {
            return false;
        }
        Block b = s.state().getBlock();
        if (!b.getType().isAir() && !(b.isLiquid() && b.getBlockData() instanceof org.bukkit.block.data.Levelled l
                && l.getLevel() > 0)) {
            return false;
        }
        return s.state().update(true, false);
    }

    /**
     * True if the chunk of a broken block is loaded, so putting it back won't load it from disk on the main thread.
     * Anything that isn't a snapshot of ours counts as ready (putting it back does nothing then).
     */
    static boolean loaded(Object broken) {
        if (!(broken instanceof Snapshot s)) {
            return true;
        }
        BlockState st = s.state();
        return st.getWorld().isChunkLoaded(st.getX() >> 4, st.getZ() >> 4);
    }

    static Location loc(World w, Vector v) {
        return v.toLocation(w);
    }
}
