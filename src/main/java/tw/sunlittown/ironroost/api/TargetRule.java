package tw.sunlittown.ironroost.api;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

import java.util.UUID;

/**
 * Another plugin's say in whom turrets and drones attack, for example a peacekeeping mode that spares players who
 * haven't attacked anyone. Add it with {@link IronroostApi#registerTargetRule}. It is asked before a unit picks a target,
 * again before each shot, and for everyone a blast would reach, so no ammo is spent on somebody it spares. It can only
 * spare: the menu's switches, the trusted list and protection plugins still apply. Healing and shielding aren't asked
 * about, nor are hand-held guns.
 *
 * <p>Called on the main thread, often, so it should answer from memory. An exception thrown by it counts as "don't attack"
 * and is logged now and then.
 */
@FunctionalInterface
public interface TargetRule {

    /** False = this unit doesn't attack this target now. */
    boolean mayAttack(Attempt attempt);

    /**
     * One unit that would attack one target.
     *
     * @param unitId  the turret or drone (see {@link IronroostApi#unit})
     * @param owner   its owner
     * @param kind    a turret or a drone
     * @param type    its type, the file name in turrets/ or drones/
     * @param target  who would be attacked
     * @param from    where the unit shoots from (a copy)
     * @param range   how far its weapon reaches, in blocks
     * @param ordered true if its owner pointed the drone at this very target
     */
    record Attempt(UUID unitId, UUID owner, UnitView.Kind kind, String type, LivingEntity target, Location from,
                   double range, boolean ordered) {
    }
}
