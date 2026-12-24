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
 * armour stands (other plugins' holograms) and dead entities are passed through, as WeaponMechanics'
 * {@code Ignore_Armor_Stand} defaults do; Ironroost-Arsenal's own drone bodies are hit (G07: guns can shoot drones down).
 */
final class BulletTracer implements BulletWorld {

    /** Entities hit although {@link #hittable} would pass through them: Ironroost-Arsenal's own drone bodies (G07). */
    private java.util.function.Predicate<Entity> alsoHit = e -> false;

    void alsoHit(java.util.function.Predicate<Entity> alsoHit) {
        this.alsoHit = alsoHit == null ? e -> false : alsoHit;
    }

    /** Entities a shooter's bullets pass through: the shooter's own drone bodies (G07 review). */
    private java.util.function.BiPredicate<Entity, UUID> passes = (e, shooter) -> false;

    void passThrough(java.util.function.BiPredicate<Entity, UUID> passes) {
        this.passes = passes == null ? (e, shooter) -> false : passes;
    }

    @Override
    public BulletHit trace(World world, Vector from, Vector direction, double distance, double size, UUID ignore) {
        return trace(world, from, direction, distance, size, ignore, java.util.Set.of());
    }

    @Override
    public BulletHit trace(World world, Vector from, Vector direction, double distance, double size, UUID ignore,
                           java.util.Set<UUID> passed) {
        if (world == null || distance <= 0) {
            return null;
        }
        RayTraceResult r = world.rayTrace(from.toLocation(world), direction, distance, FluidCollisionMode.NEVER, true,
                size / 2, e -> !passed.contains(e.getUniqueId()) && !passes.test(e, ignore) && hittable(e, ignore, alsoHit));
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

    static boolean hittable(Entity e, UUID ignore, java.util.function.Predicate<Entity> alsoHit) {
        if (!(e instanceof LivingEntity l) || l.isDead() || e.getUniqueId().equals(ignore)) {
            return false;
        }
        if (alsoHit.test(e)) {
            return true; // a drone body: an invisible armour stand that guns may still shoot down (G07)
        }
        if (e instanceof Player p && p.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        return !(e instanceof ArmorStand a) || !(a.isMarker() || a.isInvisible());
    }
}
