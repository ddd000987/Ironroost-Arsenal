package tw.sunlittown.ironroost.store;

import java.util.Objects;
import java.util.UUID;

/**
 * A write that was still waiting when the server stopped and couldn't reach the database, as kept on disk by
 * {@link WriteSpool} and written at the next start. Each carries the revision the database had when it was made,
 * so writing it again later can never overwrite something newer.
 */
public sealed interface PendingWrite {

    /** For log lines. */
    String describe();

    /** Save {@code record} if the database still has revision {@code expected} (0 = not stored yet). */
    record SaveUnit(UnitRecord record, long expected) implements PendingWrite {
        public SaveUnit {
            Objects.requireNonNull(record);
        }

        @Override
        public String describe() {
            return record.kind().name().toLowerCase(java.util.Locale.ROOT) + " " + record.unitId().toString().substring(0, 8)
                    + " revision " + record.revision();
        }
    }

    /** Remove unit {@code id} if the database still has revision {@code expected}, leaving revision {@code newRevision}. */
    record DeleteUnit(UUID id, long expected, long newRevision) implements PendingWrite {
        public DeleteUnit {
            Objects.requireNonNull(id);
        }

        @Override
        public String describe() {
            return "removal of unit " + id.toString().substring(0, 8);
        }
    }

    /** Save a player's profile (and friends list) if the database still has revision {@code expected} (0 = not stored yet). */
    record SaveProfile(ProfileRecord profile, long expected) implements PendingWrite {
        public SaveProfile {
            Objects.requireNonNull(profile);
        }

        @Override
        public String describe() {
            return "profile of player " + profile.owner().toString().substring(0, 8) + " revision " + profile.revision();
        }
    }
}
