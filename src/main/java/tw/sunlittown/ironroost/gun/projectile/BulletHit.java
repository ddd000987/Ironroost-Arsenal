package tw.sunlittown.ironroost.gun.projectile;

import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import tw.sunlittown.turrets.model.BlockPos;

/**
 * What a bullet's path hit first: a living entity (with its hit box, for the hit zone) or a block.
 *
 * @param point  where the path met it
 * @param along  blocks along the traced segment from its start to {@code point}
 * @param entity the entity hit, or null for a block
 * @param box    the entity's hit box (null for a block)
 * @param block  the block's material name for a block hit (null for an entity)
 * @param face   the outward normal of the block face that was hit (a unit vector along one axis), or null when it isn't
 *               known; thrown grenades bounce off it
 * @param turret the block of the turret whose upper half was hit (it counts as a block), else null
 */
public record BulletHit(Vector point, double along, LivingEntity entity, BoundingBox box, String block, Vector face,
                        BlockPos turret) {

    public static BulletHit entity(Vector point, double along, LivingEntity entity, BoundingBox box) {
        return new BulletHit(point, along, entity, box, null, null, null);
    }

    public static BulletHit block(Vector point, double along, String material) {
        return block(point, along, material, null);
    }

    public static BulletHit block(Vector point, double along, String material, Vector face) {
        return new BulletHit(point, along, null, null, material == null ? "" : material, face, null);
    }

    public static BulletHit tower(Vector point, double along, String material, Vector face, BlockPos turret) {
        return new BulletHit(point, along, null, null, material, face, turret);
    }

    public boolean isEntity() {
        return entity != null;
    }
}
