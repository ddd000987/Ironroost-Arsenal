package tw.sunlittown.ironroost.gun.projectile;

import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * What a bullet's path hit first: a living entity (with its hit box, for the hit zone) or a block.
 *
 * @param point  where the path met it
 * @param along  blocks along the traced segment from its start to {@code point}
 * @param entity the entity hit, or null for a block
 * @param box    the entity's hit box (null for a block)
 * @param block  the block's material name for a block hit (null for an entity)
 */
public record BulletHit(Vector point, double along, LivingEntity entity, BoundingBox box, String block) {

    public static BulletHit entity(Vector point, double along, LivingEntity entity, BoundingBox box) {
        return new BulletHit(point, along, entity, box, null);
    }

    public static BulletHit block(Vector point, double along, String material) {
        return new BulletHit(point, along, null, null, material == null ? "" : material);
    }

    public boolean isEntity() {
        return entity != null;
    }
}
