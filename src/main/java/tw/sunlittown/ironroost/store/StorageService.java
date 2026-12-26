package tw.sunlittown.ironroost.store;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * The plugin's storage, put together: the database connection, the tables, the write queue, and in a shared
 * database (MySQL/MariaDB) this server's identity, its settings fingerprint and the player leases.
 *
 * <p>{@link #tick()} is called about four times a second on the main thread. Database work runs on {@code async};
 * results that change game state come back on {@code main}.
 */
public final class StorageService implements AutoCloseable {

    /** What /ars status shows. */
    public record Status(StorageType type, String where, String serverId, boolean shared, boolean connected,
                         int leasesHeld, int playersWaiting, int pendingWrites, String lastError, int otherServers,
                         List<String> configMismatches) {
    }

    /** How long shutdown waits for waiting writes. */
    static final long FLUSH_TIMEOUT_MILLIS = 10_000;
    static final long LEASE_RETRY_MILLIS = 250;

    private final StorageSettings settings;
    private final Database db;
    private final UnitRepository units;
    private final LeaseRepository leaseRepo;
    private final ServerRegistry servers;
    private final PlayerLeases leases;
    private final WriteQueue queue;
    private final String pluginVersion;
    private final String instanceId = UUID.randomUUID().toString();
    private final Path dataFolder;
    private final Executor async;
    private final Executor main;
    private final LongSupplier clock;
    private final Logger logger;
    private final Map<String, WriteQueue.Listener> refusalHandlers = new ConcurrentHashMap<>();

    private volatile ConfigFingerprint fingerprint;
    private volatile boolean connected = true;
    private volatile List<String> mismatches = List.of();
    private volatile int otherServers;
    private volatile boolean heartbeatBusy;
    /** True once another instance took this server-id (said once, not at every heartbeat). */
    private volatile boolean idTaken;
    private long nextHeartbeat;
    private long nextDrain;
    /** Read by other threads too (the heartbeat, placeholders). */
    private volatile boolean closed;
    private WriteSpool.Replayed replayed = WriteSpool.Replayed.NONE;
    private long shutdownWaitMillis = FLUSH_TIMEOUT_MILLIS;

    private StorageService(StorageSettings settings, Database db, String pluginVersion, Path dataFolder, Executor async,
                           Executor main, LongSupplier clock, Logger logger, java.util.function.LongSupplier fixedDbNow) {
        this.settings = settings;
        this.db = db;
        this.pluginVersion = pluginVersion;
        this.dataFolder = dataFolder;
        this.async = async;
        this.main = main;
        this.clock = clock;
        this.logger = logger;
        this.units = new UnitRepository(db);
        this.queue = new WriteQueue(logger, clock, settings.queueLimit(), this::refused);
        if (settings.shared()) {
            this.leaseRepo = new LeaseRepository(db, fixedDbNow);
            this.servers = new ServerRegistry(db, fixedDbNow);
            this.leases = new PlayerLeases(leaseRepo, settings.serverId(), settings, LEASE_RETRY_MILLIS, async, main, clock, logger);
        } else {
            this.leaseRepo = null;
            this.servers = null;
            this.leases = PlayerLeases.standalone(main, clock, logger);
        }
    }

    /**
     * Connects, sets up or upgrades the tables and, in a shared database, registers this server. Fails (with a
     * message for the server owner) instead of starting on data it can't read or would share wrongly.
     */
    public static StorageService open(StorageSettings s, Path dataFolder, String pluginVersion, Executor async, Executor main,
                                      LongSupplier clock, Logger logger) throws StorageException {
        return open(s, dataFolder, pluginVersion, async, main, clock, logger, null);
    }

    /** {@code fixedDbNow} stands in for the database clock in leases and the server list (tests only). */
    public static StorageService open(StorageSettings s, Path dataFolder, String pluginVersion, Executor async, Executor main,
                                      LongSupplier clock, Logger logger, LongSupplier fixedDbNow) throws StorageException {
        return open(s, dataFolder, pluginVersion, async, main, clock, logger, fixedDbNow, Thread::sleep);
    }

    /**
     * {@code waiter} waits while another instance's row under this server-id is watched (see
     * {@link ServerRegistry#registerWaiting}); tests move a clock instead of sleeping.
     */
    public static StorageService open(StorageSettings s, Path dataFolder, String pluginVersion, Executor async, Executor main,
                                      LongSupplier clock, Logger logger, LongSupplier fixedDbNow, ServerRegistry.Waiter waiter)
            throws StorageException {
        Database db = Database.open(s, dataFolder);
        StorageService started = null;
        try {
            Schema.upgrade(db, pluginVersion);
            StorageService service = new StorageService(s, db, pluginVersion, dataFolder, async, main, clock, logger, fixedDbNow);
            started = service;
            service.fingerprint = ConfigFingerprint.compute(dataFolder);
            if (s.shared()) {
                try {
                    service.servers.registerWaiting(s.serverId(), service.instanceId, pluginVersion, service.fingerprint, "turrets",
                            s.leaseSeconds() * 1000L, waiter, left -> logger.warning("storage.server-id '" + s.serverId()
                                    + "' was in use until a few seconds ago (this server crashed, or another server uses the same id)."
                                    + " Waiting up to " + (left + 999) / 1000 + " seconds to see whether that server is still running."));
                } catch (ServerRegistry.DuplicateServerException e) {
                    throw new StorageException("Another running server uses storage.server-id '" + s.serverId() + "' in this"
                            + " database (it wrote " + e.ageMillis() / 1000 + " seconds ago). Every server sharing a database needs"
                            + " its own server-id.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new StorageException("Starting was interrupted while waiting for storage.server-id '" + s.serverId()
                            + "' to be free.");
                }
                service.checkOthers();
            }
            service.replayed = WriteSpool.replay(dataFolder, s.serverId(), s.describe(), java.util.Set.of(db.description()),
                    service.units, logger);
            return service;
        } catch (StorageException e) {
            unregister(started);
            db.close();
            throw e;
        } catch (SQLException | IOException | RuntimeException e) {
            unregister(started);
            db.close();
            throw new StorageException("Starting the storage (" + s.describe() + ") failed: " + e.getMessage(), e);
        } catch (Error e) {
            unregister(started);
            db.close();
            throw e;
        }
    }

    /**
     * A start that fails after this server signed in to a shared database (for example on an unreadable
     * data/pending-writes.dat) signs out again, so the next start isn't refused as "another server with this
     * server-id" for the lease time.
     */
    private static void unregister(StorageService started) {
        if (started == null || !started.settings.shared()) {
            return;
        }
        try {
            started.servers.goodbye(started.settings.serverId(), started.instanceId);
        } catch (SQLException | RuntimeException ignored) {
            // the database may be what failed; the row runs out by itself
        }
    }

    public StorageSettings settings() { return settings; }
    public Database database() { return db; }
    public UnitRepository units() { return units; }
    public PlayerLeases leases() { return leases; }
    public WriteQueue queue() { return queue; }
    public boolean shared() { return settings.shared(); }
    public String serverId() { return settings.serverId(); }
    public String instanceId() { return instanceId; }
    public ConfigFingerprint fingerprint() { return fingerprint; }
    /** Settings files that differ from other servers', as lines for the server owner (empty when all match). */
    public List<String> configMismatches() { return mismatches; }
    /** The lease repository (shared database only, otherwise null). */
    public LeaseRepository leaseRepository() { return leaseRepo; }
    public ServerRegistry servers() { return servers; }

    /** Handles writes the database refused whose key starts with {@code prefix} (one handler per kind of key). */
    public void onRefused(String prefix, WriteQueue.Listener handler) {
        refusalHandlers.put(prefix, handler);
    }

    private void refused(WriteQueue.Op op, WriteResult result) {
        for (Map.Entry<String, WriteQueue.Listener> e : refusalHandlers.entrySet()) {
            if (op.key().startsWith(e.getKey())) {
                e.getValue().refused(op, result);
                return;
            }
        }
        logger.warning("The database refused a write (" + op.describe() + ", " + result + ") and nothing handles it.");
    }

    /** Queues a write and starts writing soon (off the main thread). */
    public void write(WriteQueue.Op op) {
        queue.add(op);
        requestDrain();
    }

    public void requestDrain() {
        if (!closed) {
            async.execute(queue::drain);
        }
    }

    /** True when too many writes are waiting: refuse new things to save until the database catches up. */
    public boolean backedUp() {
        return queue.full();
    }

    /** Main thread, about four times a second: leases, retries of failed writes, the heartbeat. */
    public void tick() {
        if (closed) {
            return;
        }
        long now = clock.getAsLong();
        leases.tick();
        if (now >= nextDrain) {
            nextDrain = now + 1000;
            if (!queue.isEmpty()) {
                requestDrain();
            }
        }
        if (settings.shared() && now >= nextHeartbeat && !heartbeatBusy) {
            nextHeartbeat = now + settings.renewSeconds() * 1000L;
            heartbeatBusy = true;
            async.execute(() -> {
                try {
                    boolean ours = servers.heartbeat(settings.serverId(), instanceId, fingerprint);
                    if (closed) {
                        return; // stopping: it said goodbye, so a heartbeat finding that is no other server
                    }
                    boolean toldBefore = idTaken;
                    idTaken = !ours;
                    if (!ours && !toldBefore) {
                        logger.severe("Another server took storage.server-id '" + settings.serverId() + "' in the shared database."
                                + " Give each server its own server-id and restart, or both will change the same turrets.");
                    }
                    checkOthers();
                    if (!connected) {
                        logger.info("The database (" + db.description() + ") answers again.");
                    }
                    connected = true;
                } catch (SQLException | RuntimeException e) {
                    if (connected && !closed) {
                        logger.warning("The database (" + db.description() + ") doesn't answer: " + e.getMessage());
                    }
                    connected = false;
                } finally {
                    heartbeatBusy = false;
                }
            });
        } else if (!settings.shared() && now >= nextHeartbeat) {
            nextHeartbeat = now + 10_000;
            connected = !queue.failing();
        }
    }

    /** Compares this server's settings fingerprint with every other running server's; warns when that changes. */
    private void checkOthers() throws SQLException {
        List<ServerRegistry.ServerRow> rows = servers.others(settings.serverId(), settings.leaseSeconds() * 2000L);
        List<String> found = new ArrayList<>();
        for (ServerRegistry.ServerRow r : rows) {
            if (!r.fingerprint().equals(fingerprint.hash())) {
                List<String> files = fingerprint.differences(r.files());
                found.add("server '" + r.serverId() + "': " + (files.isEmpty() ? "different settings" : String.join(", ", files)));
            }
        }
        otherServers = rows.size();
        List<String> before = mismatches;
        mismatches = List.copyOf(found);
        if (!found.isEmpty() && !found.equals(before)) {
            logger.warning("Servers sharing this database use different weapon or unit files, so the same turret or drone"
                    + " works differently on each: " + String.join("; ", found) + ". Copy the same ammo.yml, weapons/, drones/"
                    + " and turrets/ to every server.");
        } else if (found.isEmpty() && !before.isEmpty()) {
            logger.info("All servers sharing this database now use the same weapon and unit files.");
        }
    }

    /** After a reload: the files may have changed, so the fingerprint is worked out again (and compared next heartbeat). */
    public void refreshFingerprint() {
        try {
            fingerprint = ConfigFingerprint.compute(dataFolder);
            nextHeartbeat = 0;
        } catch (IOException e) {
            logger.warning("Working out the settings fingerprint failed: " + e.getMessage());
        }
    }

    public Status status() {
        return new Status(settings.type(), db.description(), settings.serverId(), settings.shared(), connected && !queue.failing(),
                leases.held(), leases.waiting(), queue.size(), queue.lastError(), otherServers, mismatches);
    }

    /**
     * Writes whatever is waiting (for up to {@code timeoutMillis}) right now, on the calling thread. Returns the number
     * of writes still waiting.
     */
    public int flush(long timeoutMillis) {
        return queue.flush(timeoutMillis, 250).size();
    }

    /** Stops: writes what is waiting, gives up this server's leases and closes the connection. */
    @Override
    public void close() {
        close(settings.shared());
    }

    /** {@code shared}: whether other servers use this database too (tests say so for a SQLite file). */
    public void close(boolean shared) {
        if (closed) {
            return;
        }
        closed = true;
        List<WriteQueue.Op> left = queue.flush(shutdownWaitMillis, 250);
        if (!left.isEmpty()) {
            if (shared) {
                left = withoutHandOvers(left);
            }
            boolean kept = spool(left);
            for (WriteQueue.Op op : left) {
                queue.settle(op.key(), kept || op.pending() == null ? WriteQueue.Outcome.SAVED : WriteQueue.Outcome.DROPPED);
            }
        }
        if (settings.shared()) {
            try {
                if (left.isEmpty()) { // else the leases run out by themselves: the next server waits for these writes
                    leaseRepo.releaseAll(settings.serverId());
                }
                servers.goodbye(settings.serverId(), instanceId);
            } catch (SQLException e) {
                logger.warning("Giving up this server's data leases failed (" + e.getMessage() + "); they run out by themselves in "
                        + settings.leaseSeconds() + " seconds.");
            }
        }
        leases.clear();
        db.close();
    }

    public boolean closed() {
        return closed;
    }

    /** How long stopping waits for waiting writes before keeping them on disk (10 seconds; tests make it shorter). */
    public void setShutdownWait(long millis) {
        this.shutdownWaitMillis = Math.max(0, millis);
    }

    /** What writing the changes kept at the last stop did (at start). */
    /** Records ammo.yml's rates and changes stored balances of kinds whose rounds per item changed (AmmoRates). */
    public List<AmmoRates.Change> reconcileAmmoRates(java.util.Map<String, AmmoRates.Rate> current) throws SQLException {
        return AmmoRates.reconcile(db, current, clock.getAsLong());
    }

    public WriteSpool.Replayed replayed() {
        return replayed;
    }

    /**
     * Drops the writes that take ammo or a drone from a player's drones and that somebody waits for. Other servers read
     * what the database has, so handing the items out here would double them: the drones keep them instead.
     */
    private List<WriteQueue.Op> withoutHandOvers(List<WriteQueue.Op> left) {
        List<WriteQueue.Op> rest = new java.util.ArrayList<>();
        for (WriteQueue.Op op : left) {
            if (op.pending() instanceof PendingWrite.SaveUnit u && u.record().kind() != tw.sunlittown.ironroost.core.UnitKind.TURRET
                    && queue.awaited(op.key())) {
                logger.warning("Stopping without the database: " + op.describe() + " is not saved, and what was being taken out"
                        + " of it stays in it.");
                queue.cancel(op.key());
            } else {
                rest.add(op);
            }
        }
        return rest;
    }

    /**
     * Keeps the writes that couldn't reach the database in data/pending-writes.dat, to be written at the next start
     * (see {@link WriteSpool}). Only when even that fails are they lost.
     */
    private boolean spool(List<WriteQueue.Op> left) {
        List<PendingWrite> keep = new java.util.ArrayList<>();
        for (WriteQueue.Op op : left) {
            PendingWrite p = op.pending();
            if (p != null) {
                keep.add(p);
            }
        }
        if (keep.isEmpty()) {
            return true;
        }
        try {
            WriteSpool.write(dataFolder, settings.serverId(), settings.describe(), System.currentTimeMillis(), keep);
            logger.warning(keep.size() + " change(s) could not be written to the database before stopping (" + queue.lastError()
                    + "). They are kept in data/" + WriteSpool.FILE + " and written at the next start.");
            return true;
        } catch (IOException | RuntimeException e) {
            logger.severe(keep.size() + " change(s) could not be written to the database before stopping (" + queue.lastError()
                    + "), and keeping them in data/" + WriteSpool.FILE + " failed too (" + e.getMessage() + "). They are lost;"
                    + " the data in the database is the last that was saved.");
            return false;
        }
    }
}
