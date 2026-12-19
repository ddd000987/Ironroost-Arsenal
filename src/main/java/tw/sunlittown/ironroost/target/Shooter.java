package tw.sunlittown.ironroost.target;

import tw.sunlittown.ironroost.core.UnitRef;

import java.util.UUID;

/**
 * A unit as the shared target rules see it: whose it is, what its owner told it to shoot and how far it reaches.
 * Turrets and drones each give one of these, so every rule (groups, friends, protection, peacekeeping…) is written
 * once for both. Main thread only; a shooter is cheap and made fresh for each scan, so it is never stale.
 */
public interface Shooter {

    UnitRef ref();

    default UUID owner() {
        return ref().ownerId();
    }

    default String typeId() {
        return ref().typeId();
    }

    /** The target rules for this unit's type (config.yml {@code targeting}, with the type's own changes). */
    Targeting targeting();

    /** True if the owner switched this target group on. */
    boolean targets(TargetCategory category);

    Priority priority();

    /** True if this player is on the unit's own trusted list (not the owner's town or friends). */
    boolean trusts(UUID player);

    /** How far the unit's weapon reaches, in blocks. */
    double range();
}
