package tw.sunlittown.ironroost.store;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A player's own saved values (drones use them from M07). {@code revision} 0 means not stored yet.
 *
 * @param resumeRequested the player's drone was out when they left, so it comes back where they arrive
 * @param friends         the player's own friends list (plan 1.2: friends are per player and follow them to every
 *                        server): players their drones never shoot, kept in {@link #FRIEND_ORDER}
 * @param packChoice      whether they installed the resource pack themselves, as far as they said
 */
public record ProfileRecord(UUID owner, String groupId, String lastDroneType, boolean resumeRequested,
                            List<UnitRecord.TrustEntry> friends, PackChoice packChoice, long revision) {

    /** Friends are kept sorted by name (case ignored), then id, so every database gives them back the same way. */
    public static final java.util.Comparator<UnitRecord.TrustEntry> FRIEND_ORDER = java.util.Comparator
            .comparing((UnitRecord.TrustEntry t) -> t.name().toLowerCase(java.util.Locale.ROOT))
            .thenComparing(UnitRecord.TrustEntry::member);

    public ProfileRecord {
        Objects.requireNonNull(owner);
        java.util.List<UnitRecord.TrustEntry> sorted = new java.util.ArrayList<>(friends == null ? List.of() : friends);
        sorted.sort(FRIEND_ORDER);
        friends = List.copyOf(sorted);
        packChoice = packChoice == null ? PackChoice.UNASKED : packChoice;
        if (revision < 0) {
            throw new IllegalArgumentException("negative revision");
        }
    }

    /** A profile of a player who was never asked about the pack. */
    public ProfileRecord(UUID owner, String groupId, String lastDroneType, boolean resumeRequested,
                         List<UnitRecord.TrustEntry> friends, long revision) {
        this(owner, groupId, lastDroneType, resumeRequested, friends, PackChoice.UNASKED, revision);
    }

    /** A profile without friends. */
    public ProfileRecord(UUID owner, String groupId, String lastDroneType, boolean resumeRequested, long revision) {
        this(owner, groupId, lastDroneType, resumeRequested, List.of(), revision);
    }

    public ProfileRecord withRevision(long r) {
        return new ProfileRecord(owner, groupId, lastDroneType, resumeRequested, friends, packChoice, r);
    }

    /** True when everything but the revision is the same. */
    public boolean sameContent(ProfileRecord o) {
        return o != null && withRevision(0).equals(o.withRevision(0));
    }
}
