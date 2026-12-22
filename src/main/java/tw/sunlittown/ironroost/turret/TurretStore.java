package tw.sunlittown.ironroost.turret;

import tw.sunlittown.ironroost.store.PendingWrite;
import tw.sunlittown.ironroost.store.StorageException;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.ironroost.store.WriteResult;
import tw.sunlittown.turrets.model.Turret;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

/**
 * Saves this server's turrets to the database. Each save compares every turret with what was last sent to the
 * database and queues only the ones that changed, each with its next revision; removed turrets are queued as
 * removals. Turret features keep changing turrets as before and only say "something changed" — they don't need to
 * know about the database.
 *
 * <p>When the database refuses a write because the stored turret is newer (another server or an admin changed it),
 * the turret is read again and the database's values are put in the placed turret, rather than overwriting them.
 * When the turret was removed in the database, it is taken off this server's list (its block stays).
 */
public final class TurretStore {

    /** What a turret's revision is in the database, and what was last sent for it. */
    private record Sent(UnitRecord record) {
    }

    /** Told when a turret was read again from the database: put the record in it (null = it is gone). Main thread. */
    public interface Reloaded {
        void reloaded(UUID id, UnitRecord record);
    }

    public static final String KEY_PREFIX = "unit:";

    private final StorageService storage;
    private final String serverId;
    private final Logger logger;
    private final Executor main;
    private final Map<UUID, Sent> sent = new HashMap<>();
    private Reloaded reloaded = (id, r) -> { };

    public TurretStore(StorageService storage, Executor main, Logger logger) {
        this.storage = storage;
        this.serverId = storage.serverId();
        this.main = main;
        this.logger = logger;
        storage.onRefused(KEY_PREFIX, this::refused);
    }

    public void onReloaded(Reloaded r) {
        this.reloaded = r;
    }

    public StorageService storage() {
        return storage;
    }

    /** Reads this server's turrets. Fails (rather than returning none) when the database can't be read. Start only. */
    public List<Turret> load(List<String> problems) throws StorageException {
        List<UnitRecord> records;
        try {
            records = storage.units().loadTurrets(serverId);
        } catch (SQLException e) {
            throw new StorageException("Reading the turrets from " + storage.database().description() + " failed: " + e.getMessage(), e);
        }
        List<Turret> out = new ArrayList<>();
        Set<tw.sunlittown.turrets.model.BlockPos> taken = new HashSet<>();
        for (UnitRecord r : records) {
            try {
                Turret t = TurretRecords.fromRecord(r);
                if (!taken.add(t.pos())) {
                    problems.add("Turret " + t.shortId() + " is stored at the same block as another turret; it is not placed (its data is kept)");
                    continue;
                }
                out.add(t);
                sent.put(t.id(), new Sent(r));
            } catch (RuntimeException e) {
                problems.add("Turret " + r.unitId() + " could not be read (" + e.getMessage() + "); it is not placed, but the data is kept");
            }
        }
        return out;
    }

    /** How an import went: turrets added, and turrets the database refused (they are listed in the problems). */
    public record Imported(int added, int refused) {
    }

    /**
     * Adds turrets read from somewhere else (the old data/turrets.yml) that the database doesn't have yet, writing
     * them at once. Running it again adds nothing twice. A turret the database refuses (for example because another
     * stored turret already stands on its block) is reported in {@code problems} and skipped; the others go on.
     * Fails only when the database can't be reached.
     */
    public Imported importTurrets(Collection<Turret> turrets, List<String> problems) throws StorageException {
        int added = 0;
        int refused = 0;
        for (Turret t : turrets) {
            try {
                if (storage.units().state(t.id()).exists()) {
                    continue;
                }
                UnitRecord r = TurretRecords.toRecord(t, serverId, 1);
                if (storage.units().save(r, 0, serverId) == WriteResult.DONE) {
                    added++;
                }
            } catch (SQLException | RuntimeException e) {
                if (!WriteQueue.rejectedForContent(e)) {
                    throw new StorageException("Writing the old turrets to " + storage.database().description() + " failed: "
                            + e.getMessage(), e);
                }
                refused++;
                problems.add("Turret " + t.shortId() + " at " + t.pos() + " from data/turrets.yml could not be stored ("
                        + e.getMessage() + ")");
            }
        }
        return new Imported(added, refused);
    }

    /** Queues every turret that changed since the last save, and every removal. Main thread. Returns the number queued. */
    public int capture(Collection<Turret> turrets) {
        int queued = 0;
        Set<UUID> present = new HashSet<>();
        for (Turret t : turrets) {
            present.add(t.id());
        }
        for (UUID id : new ArrayList<>(sent.keySet())) {
            if (!present.contains(id)) {
                long rev = sent.remove(id).record().revision();
                refusalsAtRemoval.put(id, refusals(id));
                storage.queue().add(new Delete(id, rev, rev + 1));
                queued++;
            }
        }
        for (Turret t : turrets) {
            Sent last = sent.get(t.id());
            long rev = last == null ? 0 : last.record().revision();
            UnitRecord now = TurretRecords.toRecord(t, serverId, rev + 1);
            if (last != null && last.record().sameContent(now)) {
                continue;
            }
            sent.put(t.id(), new Sent(now));
            storage.queue().add(new Save(now, rev));
            queued++;
        }
        if (queued > 0) {
            storage.requestDrain();
        }
        return queued;
    }

    /** The revision last sent for a turret (0 if never). */
    public long revision(UUID id) {
        Sent s = sent.get(id);
        return s == null ? 0 : s.record().revision();
    }

    /** Forgets a turret without removing it from the database (it left this server's list some other way). */
    public void forget(UUID id) {
        sent.remove(id);
        storage.queue().cancel(KEY_PREFIX + id);
    }

    /** Writes of each turret the database refused (any thread). */
    private final java.util.concurrent.ConcurrentHashMap<UUID, java.util.concurrent.atomic.AtomicLong> refusals =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** How many writes of this turret the database has refused so far (a newer version was there, or it was gone). */
    public long refusals(UUID id) {
        var n = refusals.get(id);
        return n == null ? 0 : n.get();
    }

    /** Turrets whose save was refused and whose database version isn't in the placed turret yet (any thread). */
    private final Set<UUID> rereading = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Rounds by kind the database had at each turret's last refused write (any thread). */
    private final Map<UUID, Map<String, Long>> roundsSeen = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * True from a refused save until the database's version is in the placed turret. The turret still shows what
     * the database refused until then, so nothing of it may be saved, put in or taken out meanwhile.
     */
    public boolean rereading(UUID id) {
        return rereading.contains(id);
    }

    /**
     * The rounds by kind the database had when it last refused a write of this turret (none when the turret was gone,
     * another server's or couldn't be read), or null if it never refused one.
     */
    public Map<String, Long> roundsSeen(UUID id) {
        return roundsSeen.get(id);
    }

    /** How many writes had been refused when each removed turret's removal was queued (main thread). */
    private final Map<UUID, Long> refusalsAtRemoval = new HashMap<>();

    /** True if the database refused a write of this turret since its removal was queued here. Main thread. */
    public boolean refusedSinceRemoval(UUID id) {
        Long before = refusalsAtRemoval.get(id);
        return before != null && refusals(id) != before;
    }

    private void refused(WriteQueue.Op op, WriteResult result) {
        UUID id = UUID.fromString(op.key().substring(KEY_PREFIX.length()));
        boolean held = op instanceof Save && !rereading.add(id);
        // counted after the turret is marked, so a removal that sees this refusal as old also sees the mark
        refusals.computeIfAbsent(id, k -> new java.util.concurrent.atomic.AtomicLong()).incrementAndGet();
        if (held) {
            return; // a later save held back by Save.run: the database's version is already on its way
        }
        boolean removing = op instanceof Delete || op instanceof Reread again && again.removing;
        Optional<UnitRecord> fresh;
        try {
            fresh = storage.units().load(id);
        } catch (SQLException | RuntimeException e) {
            // the turret stays held still (its next save could overwrite the other change), and the queue repeats
            // the read until it works
            roundsSeen.put(id, Map.of());
            logger.warning("Turret " + id + " was changed elsewhere and reading it again failed (" + e.getMessage()
                    + "); it is tried again.");
            storage.queue().add(new Reread(id, removing));
            return;
        }
        UnitRecord r = fresh.orElse(null);
        if (r != null && (r.location() == null || !serverId.equals(r.location().serverId()))) {
            r = null; // it belongs to another server now
        }
        Map<String, Long> rounds = new HashMap<>();
        if (r != null) {
            r.ammo().forEach(a -> rounds.merge(a.sourceId(), a.rounds(), Long::sum));
        }
        roundsSeen.put(id, Map.copyOf(rounds));
        if (removing && r != null) {
            // the turret is gone from this server's world, so its row must go too: remove the newer version
            logger.warning("Turret " + id + " was changed in the database by someone else while it was being removed here;"
                    + " removing the newer version too.");
            storage.queue().add(new Delete(id, r.revision(), r.revision() + 1));
            return;
        }
        UnitRecord finalRecord = r;
        logger.warning("Turret " + id + " was " + (finalRecord == null ? "removed" : "changed") + " in the database by someone else ("
                + result + "); this server takes the database's version instead of overwriting it.");
        main.execute(() -> {
            rereading.remove(id);
            if (!sent.containsKey(id)) {
                // taken down here while this waited: the queued removal has to stay, or the turret comes back
                if (finalRecord == null) {
                    storage.queue().cancel(op.key());
                }
                return;
            }
            storage.queue().cancel(op.key());
            if (finalRecord == null) {
                sent.remove(id);
            } else {
                sent.put(id, new Sent(finalRecord));
            }
            reloaded.reloaded(id, finalRecord);
        });
    }

    /** Writes a turret if the database still has {@code expected}. */
    final class Save implements WriteQueue.Op {
        final UnitRecord record;
        final long expected;
        /** Earlier tries whose commit got no answer (see {@code UnitRepository.save}). */
        private final List<UnitRecord> unanswered;

        Save(UnitRecord record, long expected) {
            this(record, expected, new ArrayList<>());
        }

        private Save(UnitRecord record, long expected, List<UnitRecord> unanswered) {
            this.record = record;
            this.expected = expected;
            this.unanswered = unanswered;
        }

        @Override public String key() { return KEY_PREFIX + record.unitId(); }

        @Override public WriteResult run() throws SQLException {
            // built on a save the database refused: its revision could match the other change's and overwrite it
            if (rereading.contains(record.unitId())) {
                return WriteResult.STALE;
            }
            return storage.units().save(record, expected, serverId, unanswered);
        }

        @Override public WriteQueue.Op merge(WriteQueue.Op newer) {
            if (newer instanceof Save s) {
                return new Save(s.record, expected, unanswered);
            }
            if (newer instanceof Delete d) {
                return expected == 0 ? new Nothing(key()) : new Delete(d.id, expected, d.newRevision, unanswered);
            }
            return newer;
        }

        @Override public String describe() {
            return "turret " + record.unitId().toString().substring(0, 8) + " revision " + record.revision();
        }

        @Override public PendingWrite pending() {
            // a held-back save must not be replayed at the next start: it could overwrite the other change
            return rereading.contains(record.unitId()) ? null : new PendingWrite.SaveUnit(record, expected);
        }
    }

    /** Removes a turret if the database still has {@code expected}. */
    final class Delete implements WriteQueue.Op {
        final UUID id;
        final long expected;
        final long newRevision;
        private final List<UnitRecord> unanswered;

        Delete(UUID id, long expected, long newRevision) {
            this(id, expected, newRevision, List.of());
        }

        private Delete(UUID id, long expected, long newRevision, List<UnitRecord> unanswered) {
            this.id = id;
            this.expected = expected;
            this.newRevision = newRevision;
            this.unanswered = unanswered;
        }

        @Override public String key() { return KEY_PREFIX + id; }

        @Override public WriteResult run() throws SQLException {
            if (expected == 0) {
                return WriteResult.DONE;
            }
            WriteResult r = storage.units().delete(id, expected, newRevision, serverId);
            if (r == WriteResult.STALE) {
                long own = storage.units().ownRevision(id, unanswered);
                if (own != 0) {
                    r = storage.units().delete(id, own, newRevision, serverId);
                }
            }
            return r == WriteResult.GONE ? WriteResult.DONE : r; // already removed is what we wanted
        }

        @Override public WriteQueue.Op merge(WriteQueue.Op newer) {
            if (newer instanceof Reread) {
                return new Reread(id, true); // read first, then remove what is there
            }
            return this; // a removed turret's id is never used again
        }

        @Override public String describe() {
            return "removal of turret " + id.toString().substring(0, 8);
        }

        @Override public PendingWrite pending() {
            return expected == 0 ? null : new PendingWrite.DeleteUnit(id, expected, newRevision);
        }
    }

    /**
     * Reading a turret again after that failed right after a refused write. It writes nothing: once the turret can be
     * read, it counts as refused, which puts the database's version in place (or removes it when {@code removing}).
     */
    final class Reread implements WriteQueue.Op {
        final UUID id;
        final boolean removing;

        Reread(UUID id, boolean removing) {
            this.id = id;
            this.removing = removing;
        }

        @Override public String key() { return KEY_PREFIX + id; }

        @Override public WriteResult run() throws SQLException {
            storage.units().load(id); // throws while it still can't be read
            return WriteResult.STALE;
        }

        @Override public WriteQueue.Op merge(WriteQueue.Op newer) {
            boolean removed = newer instanceof Delete || newer instanceof Reread r && r.removing;
            return removed && !removing ? new Reread(id, true) : this;
        }

        @Override public String describe() {
            return "reading turret " + id.toString().substring(0, 8) + " again";
        }
    }

    /** A turret placed and removed before it was ever written: nothing to do. */
    record Nothing(String key) implements WriteQueue.Op {
        @Override public WriteResult run() { return WriteResult.DONE; }
        @Override public WriteQueue.Op merge(WriteQueue.Op newer) { return this; }
        @Override public String describe() { return "nothing"; }
    }
}
