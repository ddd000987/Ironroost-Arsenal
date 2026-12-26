package tw.sunlittown.ironroost.gun.projectile;

import org.bukkit.World;
import org.bukkit.util.Vector;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.health.Towers;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Set;
import java.util.UUID;

/** A world in which the upper halves of turrets stop bullets as their blocks do. */
public record TowerWorld(BulletWorld world, TurretsCore turrets) implements BulletWorld {

    @Override
    public BulletHit trace(World w, Vector from, Vector direction, double distance, double size, UUID ignore) {
        return nearer(world.trace(w, from, direction, distance, size, ignore), w, from, direction, distance);
    }

    @Override
    public BulletHit trace(World w, Vector from, Vector direction, double distance, double size, UUID ignore,
                           Set<UUID> passed) {
        return nearer(world.trace(w, from, direction, distance, size, ignore, passed), w, from, direction, distance);
    }

    @Override
    public BulletHit traceBlocks(World w, Vector from, Vector direction, double distance) {
        return nearer(world.traceBlocks(w, from, direction, distance), w, from, direction, distance);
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
