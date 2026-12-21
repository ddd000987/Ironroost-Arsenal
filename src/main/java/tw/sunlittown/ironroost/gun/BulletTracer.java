package tw.sunlittown.ironroost.gun;

import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;

import java.util.UUID;

/**
 * Bullet paths on a real server, with the server's own ray trace (blocks with their real shapes, passable blocks and
 * fluids ignored; living entities by their hit boxes grown by the bullet's size). Spectators, marker and invisible
 * armour stands (other plugins' holograms and Ironroost's own drone bodies) and dead entities are passed through, as
 * WeaponMechanics' {@code Ignore_Armor_Stand} defaults do.
 */
final class BulletTracer implements BulletWorld {

    @Override
    public BulletHit trace(World world, Vector from, Vector direction, double distance, double size, UUID ignore) {
        if (world == null || distance <= 0) {
            return null;
        }
        RayTraceResult r = world.rayTrace(from.toLocation(world), direction, distance, FluidCollisionMode.NEVER, true,
                size / 2, e -> hittable(e, ignore));
        if (r == null) {
            return null;
        }
        Vector point = r.getHitPosition();
        double along = point.distance(from);
        if (r.getHitEntity() instanceof LivingEntity e) {
            return BulletHit.entity(point, along, e, e.getBoundingBox());
        }
        return BulletHit.block(point, along, r.getHitBlock() == null ? "" : r.getHitBlock().getType().name(),
                face(r));
    }

    @Override
    public BulletHit traceBlocks(World world, Vector from, Vector direction, double distance) {
        if (world == null || distance <= 0) {
            return null;
        }
        RayTraceResult r = world.rayTraceBlocks(from.toLocation(world), direction, distance, FluidCollisionMode.NEVER, true);
        if (r == null) {
            return null;
        }
        Vector point = r.getHitPosition();
        return BulletHit.block(point, point.distance(from), r.getHitBlock() == null ? "" : r.getHitBlock().getType().name(),
                face(r));
    }

    private static Vector face(RayTraceResult r) {
        org.bukkit.block.BlockFace f = r.getHitBlockFace();
        return f == null ? null : f.getDirection();
    }

    static boolean hittable(Entity e, UUID ignore) {
        if (!(e instanceof LivingEntity l) || l.isDead() || e.getUniqueId().equals(ignore)) {
            return false;
        }
        if (e instanceof Player p && p.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        return !(e instanceof ArmorStand a) || !(a.isMarker() || a.isInvisible());
    }
}
