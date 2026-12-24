package tw.sunlittown.ironroost.drone;

import tw.sunlittown.ironroost.store.PendingWrite;
import tw.sunlittown.ironroost.store.ProfileRecord;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.ironroost.store.WriteResult;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Saves players' drones and profiles (with their friends lists) to the database, like {@code TurretStore} does for
 * turrets: each save compares with what was last sent and queues only what changed, with its next revision. Only a
 * server holding the player's data lease saves their data ({@link DronesCore} never captures otherwise).
 *
 * <p>When the database refuses a write because the stored version is newer (an admin changed it, or another server
 * wrote while this one had lost the lease), the refusal is counted for that drone (so items waiting behind a write
 * barrier are not handed over) and {@link Refused} is told, which reads the player's data again.
 */
public final class DroneStore {

    public static final String DRONE_PREFIX = "drone:";
    public static final String PROFILE_PREFIX = "profile:";

    /** Told (on the main thread) when the database refused a player's write: read their data again. */
    @FunctionalInterface
    public interface Refused {
        void refused(UUID owner);
    }

    private final StorageService storage;
    private final String serverId;
    private final Logger logger;
    private final java.util.concurrent.Executor main;
    /** Main thread: what was last sent for each drone and profile. */
    private final Map<UUID, UnitRecord> sentDrones = new java.util.HashMap<>();
    private final Map<UUID, ProfileRecord> sentProfiles = new java.util.HashMap<>();
    /** Any thread: how often the database refused each unit's (or player's) writes. */
    private final Map<UUID, AtomicLong> refusals = new ConcurrentHashMap<>();
    private Refused onRefused = owner -> { };
    private java.util.function.Consumer<UUID> onLooseRefused = unit -> { };

    /** Every key ever queued for a player, so a read can tell whether something of theirs still waits. */
    private final Map<UUID, java.util.Set<String>> keys = new ConcurrentHashMap<>();

    private void queued(UUID owner, WriteQueue.Op op) {
        keys.computeIfAbsent(owner, k -> ConcurrentHashMap.newKeySet()).add(op.key());
        storage.queue().add(op);
    }

    /** True while any write of this player's drones or profile has not reached the database. Any thread. */
    public boolean unsaved(UUID owner) {
        return keys.getOrDefault(owner, java.util.Set.of()).stream().anyMatch(storage.queue()::unsaved);
    }

    public DroneStore(StorageService storage, java.util.concurrent.Executor main, Logger logger) {
        this.storage = storage;
        this.serverId = storage.serverId();
        this.main = main;
        this.logger = logger;
        storage.onRefused(DRONE_PREFIX, this::refused);
        storage.onRefused(PROFILE_PREFIX, this::refused);
    }

    public void onRefused(Refused r) {
        this.onRefused = r;
    }

    /** Told (main thread) of a drone whose way out of a bay the database refused: it is still in there. */
    void onLooseRefused(java.util.function.Consumer<UUID> r) {
        this.onLooseRefused = r;
    }

    public StorageService storage() {
        return storage;
    }

    /** Data just read from the database: it is what the database has now. */
    public void loaded(UnitRecord drone) {
        sentDrones.put(drone.unitId(), drone);
    }

    public void loaded(ProfileRecord profile) {
        sentProfiles.put(profile.owner(), profile);
    }

    /** Forgets what was sent for a player who left (their queued writes stay queued). */
    public void forget(UUID owner, Iterable<UUID> drones) {
        sentProfiles.remove(owner);
        for (UUID id : drones) {
            sentDrones.remove(id);
        }
    }

    /** Forgets a drone that made room for another one. */
    void forgetDrone(UUID drone) {
        sentDrones.remove(drone);
    }

    /** The revision last sent for a drone (0 if never). */
    public long revision(UUID drone) {
        UnitRecord r = sentDrones.get(drone);
        return r == null ? 0 : r.revision();
    }

    public long profileRevision(UUID owner) {
        ProfileRecord p = sentProfiles.get(owner);
        return p == null ? 0 : p.revision();
    }

    /** Queues the drone if it changed since the last save. Returns true if something was queued. */
    public boolean capture(Drone d) {
        UnitRecord last = sentDrones.get(d.id());
        long rev = last == null ? 0 : last.revision();
        UnitRecord now = DroneRecords.toRecord(d, rev + 1);
        if (last != null && last.sameContent(now)) {
            return false;
        }
        sentDrones.put(d.id(), now);
        queued(now.owner(), new SaveDrone(now, rev));
        return true;
    }

    /** Queues the write that takes a drone out of its owner's bay; from here on {@link LooseDrones} sees to it. */
    UnitRecord release(UnitRecord loose) {
        UnitRecord last = sentDrones.remove(loose.unitId());
        long rev = last == null ? 0 : last.revision();
        UnitRecord now = loose.withRevision(rev + 1);
        queued(now.owner(), new SaveDrone(now, rev));
        return now;
    }

    /** Queues the profile if it changed since the last save. */
    public boolean capture(ProfileRecord p) {
        ProfileRecord last = sentProfiles.get(p.owner());
        long rev = last == null ? 0 : last.revision();
        ProfileRecord now = p.withRevision(rev + 1);
        if (last != null && last.sameContent(now)) {
            return false;
        }
        sentProfiles.put(p.owner(), now);
        queued(p.owner(), new SaveProfile(now, rev));
        return true;
    }

    /** True while a write of this drone or profile still waits in the queue (or is held back). */
    public boolean waiting(String key) {
        return storage.queue().unsaved(key);
    }

    /** How often the database refused this drone's (or player's) writes so far. */
    public long refusals(UUID id) {
        AtomicLong n = refusals.get(id);
        return n == null ? 0 : n.get();
    }

    private void refused(WriteQueue.Op op, WriteResult result) {
        UUID owner;
        UUID id;
        if (op instanceof SaveDrone s) {
            id = s.record.unitId();
            owner = s.record.owner();
        } else if (op instanceof SaveProfile p) {
            id = p.profile.owner();
            owner = id;
        } else {
            return;
        }
        refusals.computeIfAbsent(id, k -> new AtomicLong()).incrementAndGet();
        logger.warning("The database refused a write (" + op.describe() + ", " + result + "): it was changed by someone else."
                + " This server reads the player's drones again instead of overwriting them.");
        main.execute(() -> {
            storage.queue().cancel(op.key());
            if (op instanceof SaveDrone s && s.record.kind() == tw.sunlittown.ironroost.core.UnitKind.LOOSE_DRONE) {
                onLooseRefused.accept(id);
            }
            onRefused.refused(owner);
        });
    }

    /** Writes a drone if the database still has {@code expected}. */
    final class SaveDrone implements WriteQueue.Op {
        final UnitRecord record;
        final long expected;
        /** Earlier tries whose commit got no answer (see {@code UnitRepository.save}). */
        private final List<UnitRecord> unanswered;

        SaveDrone(UnitRecord record, long expected) {
            this(record, expected, new java.util.ArrayList<>());
        }

        private SaveDrone(UnitRecord record, long expected, List<UnitRecord> unanswered) {
            this.record = record;
            this.expected = expected;
            this.unanswered = unanswered;
        }

        @Override public String key() { return DRONE_PREFIX + record.unitId(); }

        @Override public WriteResult run() throws SQLException {
            return storage.units().save(record, expected, serverId, unanswered);
        }

        @Override public WriteQueue.Op merge(WriteQueue.Op newer) {
            return newer instanceof SaveDrone s ? new SaveDrone(s.record, expected, unanswered) : newer;
        }

        @Override public String describe() {
            return "drone " + record.unitId().toString().substring(0, 8) + " revision " + record.revision();
        }

        @Override public PendingWrite pending() {
            return new PendingWrite.SaveUnit(record, expected);
        }
    }

    /** Writes a player's profile and friends if the database still has {@code expected}. */
    final class SaveProfile implements WriteQueue.Op {
        final ProfileRecord profile;
        final long expected;

        SaveProfile(ProfileRecord profile, long expected) {
            this.profile = profile;
            this.expected = expected;
        }

        @Override public String key() { return PROFILE_PREFIX + profile.owner(); }

        @Override public WriteResult run() throws SQLException {
            return storage.units().saveProfile(profile, expected);
        }

        @Override public WriteQueue.Op merge(WriteQueue.Op newer) {
            return newer instanceof SaveProfile s ? new SaveProfile(s.profile, expected) : newer;
        }

        @Override public String describe() {
            return "profile of player " + profile.owner().toString().substring(0, 8) + " revision " + profile.revision();
        }

        @Override public PendingWrite pending() {
            return new PendingWrite.SaveProfile(profile, expected);
        }
    }
}
