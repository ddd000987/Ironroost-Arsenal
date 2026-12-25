package tw.sunlittown.ironroost.store;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A player's own saved values (used by drones). {@code revision} 0 means not stored yet.
 *
 * @param resumeRequested the player's drone was out when they left, so it comes back where they arrive
 * @param trusted         the player's trusted list, which follows them to every server: players their turrets, drones
 *                        and guns spare, kept in {@link #TRUSTED_ORDER}
 * @param packChoice      whether they installed the resource pack themselves, as far as they said
 */
public record ProfileRecord(UUID owner, String groupId, String lastDroneType, boolean resumeRequested,
                            List<TrustEntry> trusted, PackChoice packChoice, long revision) {

    /** One trusted player. {@code permissions} is empty for "everything a trusted player may do". */
    public record TrustEntry(UUID member, String name, String permissions) {
        public TrustEntry {
            Objects.requireNonNull(member);
            name = name == null ? "?" : name;
            permissions = permissions == null ? "" : permissions;
        }
    }

    /** Trusted players are kept sorted by name (case ignored), then id, so every database gives them back the same way. */
    public static final java.util.Comparator<TrustEntry> TRUSTED_ORDER = java.util.Comparator
            .comparing((TrustEntry t) -> t.name().toLowerCase(java.util.Locale.ROOT))
            .thenComparing(TrustEntry::member);

    public ProfileRecord {
        Objects.requireNonNull(owner);
        java.util.List<TrustEntry> sorted = new java.util.ArrayList<>(trusted == null ? List.of() : trusted);
        sorted.sort(TRUSTED_ORDER);
        trusted = List.copyOf(sorted);
        packChoice = packChoice == null ? PackChoice.UNASKED : packChoice;
        if (revision < 0) {
            throw new IllegalArgumentException("negative revision");
        }
    }

    /** A profile of a player who was never asked about the pack. */
    public ProfileRecord(UUID owner, String groupId, String lastDroneType, boolean resumeRequested,
                         List<TrustEntry> trusted, long revision) {
        this(owner, groupId, lastDroneType, resumeRequested, trusted, PackChoice.UNASKED, revision);
    }

    /** A profile without trusted players. */
    public ProfileRecord(UUID owner, String groupId, String lastDroneType, boolean resumeRequested, long revision) {
        this(owner, groupId, lastDroneType, resumeRequested, List.of(), revision);
    }

    public ProfileRecord withRevision(long r) {
        return new ProfileRecord(owner, groupId, lastDroneType, resumeRequested, trusted, packChoice, r);
    }

    /** True when everything but the revision is the same. */
    public boolean sameContent(ProfileRecord o) {
        return o != null && withRevision(0).equals(o.withRevision(0));
    }
}
