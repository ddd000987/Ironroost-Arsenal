package tw.sunlittown.ironroost.store;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * The lease of every player on this server (shared database only; with SQLite every player is ready at once).
 * When a player joins, their data is LOADING until this server gets their lease: the server they came from may
 * still be saving, so the lease is tried every {@code retryMillis} (the database decides who holds it). After
 * {@code waitSeconds} the player is told their data is still being synced, and the tries go on. Once held it is
 * renewed regularly; a renewal that fails (the lease ran out, another server took it, the database is down) makes
 * the player LOST: nothing of theirs may be written then, and the lease is tried again until it is back.
 *
 * <p>All state lives on the main thread; database calls run on {@code async} and report back on {@code main}.
 * {@link #tick()} is called a few times a second.
 */
public final class PlayerLeases {

    public enum State {
        /** Waiting for the lease: the player's data can't be used or changed yet. */
        LOADING,
        /** This server holds the lease: the player's data may be read and changed. */
        READY,
        /** The lease was lost: nothing of the player's may be written until it is back. */
        LOST
    }

    /** Told when a player's state changes. Main thread. */
    public interface Listener {
        /** The lease is held: load the player's data (again, after LOST). */
        default void ready(UUID player) { }

        /** The lease was lost: put the player's drone away and stop writing their data. */
        default void lost(UUID player) { }

        /** The player has waited {@code waitSeconds} and still has no lease (tell them their data is syncing). */
        default void stillWaiting(UUID player) { }
    }

    private static final class Session {
        final UUID player;
        final String sessionId = UUID.randomUUID().toString();
        State state = State.LOADING;
        final long joinedAt;
        long nextTry;
        long nextRenew;
        boolean busy;
        boolean toldWaiting;

        Session(UUID player, long now) {
            this.player = player;
            this.joinedAt = now;
        }
    }

    private final LeaseRepository repo;
    private final boolean enabled;
    private final String serverId;
    private final long leaseMillis;
    private final long renewMillis;
    private final long waitMillis;
    private final long retryMillis;
    private final Executor async;
    private final Executor main;
    private final LongSupplier clock;
    private final Logger logger;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    /** Leases for a shared database. */
    public PlayerLeases(LeaseRepository repo, String serverId, StorageSettings s, long retryMillis, Executor async, Executor main,
                        LongSupplier clock, Logger logger) {
        this.repo = repo;
        this.enabled = repo != null;
        this.serverId = serverId;
        this.leaseMillis = s.leaseSeconds() * 1000L;
        this.renewMillis = s.renewSeconds() * 1000L;
        this.waitMillis = s.waitSeconds() * 1000L;
        this.retryMillis = retryMillis;
        this.async = async;
        this.main = main;
        this.clock = clock;
        this.logger = logger;
    }

    /** No leases (SQLite, one server): every player is ready as soon as they join. */
    public static PlayerLeases standalone(Executor main, LongSupplier clock, Logger logger) {
        return new PlayerLeases(null, StorageSettings.STANDALONE, StorageSettings.DEFAULTS, 250, Runnable::run, main, clock, logger);
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public boolean enabled() {
        return enabled;
    }

    /** A player joined this server. */
    public void joined(UUID player) {
        Session s = new Session(player, clock.getAsLong());
        sessions.put(player, s);
        if (!enabled) {
            s.state = State.READY;
            fire(l -> l.ready(player));
            return;
        }
        tryAcquire(s);
    }

    /**
     * A player left (or moved to another server). {@code beforeRelease} runs first on the async thread: it writes
     * whatever of theirs is still waiting, so the next server reads it, and says whether everything got written. Only
     * then is the lease given up. When the writes could not be finished (the database is down), the lease is kept
     * until it runs out by itself, so the next server waits for those writes as long as it can instead of reading
     * older data at once.
     */
    public void left(UUID player, java.util.function.BooleanSupplier beforeRelease) {
        Session s = sessions.remove(player);
        if (s == null || !enabled) {
            return; // with one server nothing has to be written before the player can play elsewhere
        }
        boolean held = s.state == State.READY;
        async.execute(() -> {
            try {
                if (beforeRelease != null && held && !beforeRelease.getAsBoolean()) {
                    logger.warning("The data of player " + player + " could not all be written before they left; their lease"
                            + " is kept until it runs out (" + leaseMillis / 1000 + " seconds) so the next server waits for it.");
                    return;
                }
                repo.release(player, serverId, s.sessionId);
            } catch (SQLException | RuntimeException e) {
                logger.warning("Giving up the data lease of player " + player + " failed (" + e.getMessage()
                        + "); it runs out by itself in " + leaseMillis / 1000 + " seconds.");
            }
        });
    }

    public State state(UUID player) {
        Session s = sessions.get(player);
        return s == null ? null : s.state;
    }

    /** True when the player's data may be used and changed on this server. */
    public boolean ready(UUID player) {
        return state(player) == State.READY;
    }

    /** How many players' leases this server holds. */
    public int held() {
        int n = 0;
        for (Session s : sessions.values()) {
            if (s.state == State.READY) {
                n++;
            }
        }
        return n;
    }

    public int waiting() {
        return sessions.size() - held();
    }

    /** Tries waiting leases again and renews held ones when due. Main thread. */
    public void tick() {
        if (!enabled) {
            return;
        }
        long now = clock.getAsLong();
        for (Session s : new ArrayList<>(sessions.values())) {
            if (s.busy) {
                continue;
            }
            if (s.state == State.READY) {
                if (now >= s.nextRenew) {
                    renew(s);
                }
            } else {
                if (!s.toldWaiting && s.state == State.LOADING && now - s.joinedAt >= waitMillis) {
                    s.toldWaiting = true;
                    fire(l -> l.stillWaiting(s.player));
                }
                if (now >= s.nextTry) {
                    tryAcquire(s);
                }
            }
        }
    }

    private void tryAcquire(Session s) {
        s.busy = true;
        async.execute(() -> {
            boolean got;
            try {
                got = repo.acquire(s.player, serverId, s.sessionId, leaseMillis);
            } catch (SQLException | RuntimeException e) {
                got = false;
            }
            boolean result = got;
            main.execute(() -> {
                s.busy = false;
                if (sessions.get(s.player) != s) {
                    if (result) {
                        // the player left meanwhile: give it back
                        async.execute(() -> {
                            try {
                                repo.release(s.player, serverId, s.sessionId);
                            } catch (SQLException | RuntimeException ignored) {
                                // it runs out by itself
                            }
                        });
                    }
                    return;
                }
                long now = clock.getAsLong();
                if (result) {
                    boolean wasLost = s.state == State.LOST;
                    s.state = State.READY;
                    s.nextRenew = now + renewMillis;
                    if (wasLost) {
                        logger.info("Got the data lease of player " + s.player + " back.");
                    }
                    fire(l -> l.ready(s.player));
                } else {
                    s.nextTry = now + retryMillis;
                }
            });
        });
    }

    private void renew(Session s) {
        s.busy = true;
        async.execute(() -> {
            boolean ok;
            String error = null;
            try {
                ok = repo.renew(s.player, serverId, s.sessionId, leaseMillis);
            } catch (SQLException | RuntimeException e) {
                ok = false;
                error = e.getMessage();
            }
            boolean result = ok;
            String why = error;
            main.execute(() -> {
                s.busy = false;
                if (sessions.get(s.player) != s) {
                    return;
                }
                long now = clock.getAsLong();
                if (result) {
                    s.nextRenew = now + renewMillis;
                    return;
                }
                s.state = State.LOST;
                s.nextTry = now + retryMillis;
                logger.warning("The data lease of player " + s.player + " could not be renewed"
                        + (why == null ? " (another server holds it now)" : " (" + why + ")")
                        + "; their data is not written until it is back.");
                fire(l -> l.lost(s.player));
            });
        });
    }

    private void fire(java.util.function.Consumer<Listener> event) {
        for (Listener l : listeners) {
            try {
                event.accept(l);
            } catch (RuntimeException e) {
                logger.warning("A data lease listener failed: " + e);
            }
        }
    }

    /** At shutdown: forgets every session (the leases themselves are given up by {@link StorageService#close()}). */
    public void clear() {
        sessions.clear();
    }
}
