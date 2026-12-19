package tw.sunlittown.ironroost.core;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One kind of unit (turrets or drones) seen through the same small contract, so shared code never needs to
 * know which kind it is working with. Every call is made on the main thread.
 *
 * <p>The rules every port keeps (checked by the same test for both kinds):
 * <ul>
 *   <li>a snapshot's revision goes up whenever its state changes, also when the change was made some other way
 *       than through the port, and stays the same when nothing changed;</li>
 *   <li>{@link #applyChange} applies nothing unless the revision given is the current one ({@code STALE}),
 *       the change is valid for this kind ({@code REJECTED}) and the unit still exists ({@code GONE});
 *       a change is applied whole or not at all;</li>
 *   <li>ammo can't be changed here.</li>
 * </ul>
 */
public interface UnitPort {

    UnitKind kind();

    /** Every unit of this kind the server currently holds. */
    List<UnitRef> units();

    /** The unit's state now, or empty if there is no such unit. */
    Optional<UnitSnapshot> snapshot(UUID unitId);

    /** Where the unit acts from (a turret's muzzle, a drone's body), or empty if there is no such unit. */
    Optional<UnitPosition> origin(UUID unitId);

    /**
     * True if the unit exists and could act right now (loaded, intact, alive). Whether its owner switched it on
     * is {@link UnitSnapshot#enabled()}, a separate thing.
     */
    boolean isOperational(UUID unitId);

    /** Applies the change if {@code expectedRevision} is still the unit's revision; see the class notes. */
    ChangeResult applyChange(UUID unitId, long expectedRevision, UnitChange change);
}
