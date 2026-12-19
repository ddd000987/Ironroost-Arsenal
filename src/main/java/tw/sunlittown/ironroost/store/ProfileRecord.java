package tw.sunlittown.ironroost.store;

import java.util.Objects;
import java.util.UUID;

/**
 * A player's own saved values (drones use them from M07). {@code revision} 0 means not stored yet.
 *
 * @param resumeRequested the player's drone was out when they left, so it comes back where they arrive
 */
public record ProfileRecord(UUID owner, String groupId, String lastDroneType, boolean resumeRequested, long revision) {

    public ProfileRecord {
        Objects.requireNonNull(owner);
    }

    public ProfileRecord withRevision(long r) {
        return new ProfileRecord(owner, groupId, lastDroneType, resumeRequested, r);
    }
}
