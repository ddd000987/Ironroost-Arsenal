package tw.sunlittown.turrets;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.store.TurretRegistry;

import java.util.UUID;

/**
 * Which turret a player is looking at. A large turret's upper half has no block of its own: it is an entity, so
 * looking at a block alone would miss it (or find whatever is behind it).
 */
public final class LookedAt {

    private LookedAt() {
    }

    /** The turret an entity is the upper half of, or null. */
    public static Turret of(Platform platform, TurretRegistry turrets, Entity entity) {
        UUID id = entity == null ? null : platform.visuals().turretOf(entity);
        return id == null ? null : turrets.byId(id);
    }

    /** The turret whose upper half the player looks at, or null. */
    public static Turret upperHalf(Platform platform, TurretRegistry turrets, Player p, double distance) {
        return of(platform, turrets, p.getTargetEntity((int) Math.ceil(distance)));
    }

    /** The turret the player looks at, by its upper half or its block, or null. */
    public static Turret turret(Platform platform, TurretRegistry turrets, Player p, double distance) {
        Turret t = upperHalf(platform, turrets, p, distance);
        if (t != null) {
            return t;
        }
        var block = p.getTargetBlockExact((int) Math.ceil(distance));
        return block == null ? null : turrets.at(TurretListener.pos(block));
    }
}
