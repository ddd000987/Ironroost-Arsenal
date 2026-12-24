package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.core.UnitRef;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.Shooter;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.target.Targeting;

import java.util.UUID;

/**
 * A drone as the shared target rules see it. Its trusted players are its owner's own friends list (plan 1.2: friends
 * are per player). Made fresh for each check.
 *
 * @param chosen the target its owner locked it onto, or null
 */
public record DroneShooter(Drone drone, DroneType type, PlayerDrones pilot, double range, LivingEntity chosen)
        implements Shooter {

    /** One whose owner didn't point it at anybody. */
    public DroneShooter(Drone drone, DroneType type, PlayerDrones pilot, double range) {
        this(drone, type, pilot, range, null);
    }

    @Override
    public UnitRef ref() {
        return new UnitRef(drone.id(), drone.owner(), UnitKind.DRONE, drone.typeId());
    }

    @Override
    public Targeting targeting() {
        return GuardDuty.guards(drone) ? GuardDuty.targeting(type.targeting()) : type.targeting();
    }

    /** A guard drone strikes back whatever its target switches say. */
    @Override
    public boolean targets(TargetCategory category) {
        return GuardDuty.guards(drone) || drone.targets(category);
    }

    @Override
    public boolean ordered(LivingEntity target) {
        return chosen != null && chosen.equals(target);
    }

    @Override
    public Priority priority() {
        return drone.priority();
    }

    @Override
    public boolean trusts(UUID player) {
        return pilot.isFriend(player);
    }
}
