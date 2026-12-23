package tw.sunlittown.ironroost.drone;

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
 */
public record DroneShooter(Drone drone, DroneType type, PlayerDrones pilot, double range) implements Shooter {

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
    public Priority priority() {
        return drone.priority();
    }

    @Override
    public boolean trusts(UUID player) {
        return pilot.isFriend(player);
    }
}
