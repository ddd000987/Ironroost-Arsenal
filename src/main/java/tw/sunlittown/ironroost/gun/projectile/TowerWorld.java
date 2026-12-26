package tw.sunlittown.ironroost.gun.projectile;

import org.bukkit.World;
import org.bukkit.util.Vector;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.health.Towers;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Set;
import java.util.UUID;

/** A world that ends where no chunk is loaded, and in which the upper halves of turrets stop bullets as their blocks do. */
public record TowerWorld(BulletWorld world, TurretsCore turrets) implements BulletWorld {

    @Override
    public BulletHit trace(World w, Vector from, Vector direction, double distance, double size, UUID ignore) {
        double reach = reach(w, from, direction, distance);
        return nearer(world.trace(w, from, direction, reach, size, ignore), w, from, direction, reach);
    }

    @Override
    public BulletHit trace(World w, Vector from, Vector direction, double distance, double size, UUID ignore,
                           Set<UUID> passed) {
        double reach = reach(w, from, direction, distance);
        return nearer(world.trace(w, from, direction, reach, size, ignore, passed), w, from, direction, reach);
    }

    @Override
    public BulletHit traceBlocks(World w, Vector from, Vector direction, double distance) {
        double reach = reach(w, from, direction, distance);
        return nearer(world.traceBlocks(w, from, direction, reach), w, from, direction, reach);
    }

    /** Goes from chunk to chunk along the segment. */
    @Override
    public double reach(World w, Vector from, Vector direction, double distance) {
        if (w == null) {
            return distance;
        }
        double dx = direction.getX(), dz = direction.getZ();
        int x = from.getBlockX() >> 4, z = from.getBlockZ() >> 4;
        double gone = 0;
        while (gone < distance) {
            if (!turrets.platform().worlds().isLoaded(new BlockPos(w.getName(), x << 4, from.getBlockY(), z << 4))) {
                return gone;
            }
            double nextX = edge(from.getX(), dx, x), nextZ = edge(from.getZ(), dz, z);
            if (nextX <= nextZ) {
                x += dx > 0 ? 1 : -1;
            } else {
                z += dz > 0 ? 1 : -1;
            }
            gone = Math.max(gone, Math.min(nextX, nextZ));
        }
        return distance;
    }

    /** How far along the way this chunk ends in one direction. */
    private static double edge(double from, double way, int chunk) {
        return way == 0 ? Double.POSITIVE_INFINITY : ((way > 0 ? chunk + 1 : chunk) * 16 - from) / way;
    }

    private BulletHit nearer(BulletHit hit, World w, Vector from, Vector direction, double distance) {
        Towers.Hit tower = w == null ? null
                : turrets.towers().hit(w.getName(), from, direction, hit == null ? distance : hit.along());
        if (tower == null) {
            return hit;
        }
        TurretType type = turrets.types().get(tower.turret().typeId());
        return BulletHit.tower(tower.point(), tower.along(), type.block(), tower.face(), tower.turret().pos());
    }
}
