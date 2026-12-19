package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

/**
 * One candidate as seen by one unit, for one purpose at one phase. {@code from} is where the unit acts from
 * (its muzzle) or, at {@link Phase#IMPACT}, where the shot landed; {@code origin} is always the unit's muzzle, so
 * rules that care where the shot came from (no-PvP areas) can check both.
 */
public record TargetContext(Shooter shooter, LivingEntity candidate, TargetCategory category, double distanceSquared,
                            Location from, Location origin, Purpose purpose, Phase phase) {

    /** A candidate being picked to be hurt, from the unit's muzzle. */
    public TargetContext(Shooter shooter, LivingEntity candidate, TargetCategory category, double distanceSquared,
                         Location muzzle) {
        this(shooter, candidate, category, distanceSquared, muzzle, muzzle, Purpose.DAMAGE, Phase.SELECT);
    }

    /** The unit's muzzle (same as {@link #origin()}; kept for rules written before phases existed). */
    public Location muzzle() {
        return origin;
    }
}
