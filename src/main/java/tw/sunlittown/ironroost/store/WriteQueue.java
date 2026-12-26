package tw.sunlittown.ironroost.store;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Writes waiting to go to the database, in order, at most one per unit: a newer write for the same unit replaces the
 * waiting one in place (keeping the revision the database still has, so the optimistic check stays right).
 * {@link #drain()} writes them one after another; only one drain runs at a time, whatever thread calls it.
 *
 * <p>A write that fails (the database is down) is kept at the front and tried again later, with growing pauses;
 * failures are logged at most once a minute. A write the database refuses for what is in it is held back on its
 * own while the others go on. Nothing is dropped because of a failure. A write the database refuses
 * because someone else changed the unit first ({@link WriteResult#STALE}, {@link WriteResult#GONE}) goes to the
 * {@link Listener}, which reads the unit again.
 */
public final class WriteQueue {

    /** One write. Runs on the thread that drains. */
    public interface Op {
        /** One key per unit (or player): two ops with the same key are merged. */
        String key();

        WriteResult run() throws SQLException;

        /** This op followed by {@code newer} as one op (this one hasn't run yet). */
        Op merge(Op newer);

        /** For log lines. */
        String describe();

        /**
         * This write as it can be kept on disk when the server stops before it reached the database ({@link WriteSpool}),
         * or null when there is nothing to keep (it does nothing).
         */
        default PendingWrite pending() {
            return null;
        }
    }

    /** What became of a write somebody waited for. */
    public enum Outcome {
        /** It reached the database (or is kept on disk for the next start). */
        SAVED,
        /** The database refused it: it has a newer version, or the unit is gone. */
        REFUSED,
        /** It was given up: cancelled because the unit was read again, or lost at shutdown. */
        DROPPED
    }

    /** Told about writes the database refused. Called on the draining thread. */
    @FunctionalInterface
    public interface Listener {
        void refused(Op op, WriteResult result);
    }

    static final long FIRST_PAUSE_MILLIS = 1_000;
    static final long MAX_PAUSE_MILLIS = 30_000;
    static final long WARN_EVERY_MILLIS = 60_000;

    private final Logger logger;
    private final LongSupplier clock;
    private final int limit;
    private final Listener listener;
    private final ReentrantLock drainLock = new ReentrantLock();
    private final LinkedHashMap<String, Op> pending = new LinkedHashMap<>();

    /** Who waits for the queued write of a key, and for the one being written right now. */
    private final Map<String, List<Consumer<Outcome>>> waiting = new java.util.HashMap<>();
    private String inFlight;
    private List<Consumer<Outcome>> flight = new ArrayList<>();
    /** The key of a refused write while the listener is still being told about it, and who asked meanwhile. */
    private String refusing;
    private List<Consumer<Outcome>> askedMeanwhile = new ArrayList<>();

    private long pauseMillis;
    private long retryAt;
    private long lastWarn = Long.MIN_VALUE / 2;
    private int failuresSinceWarn;
    private String lastError;
    private long written;
    private long refused;

    public WriteQueue(Logger logger, LongSupplier clock, int limit, Listener listener) {
        this.logger = logger;
        this.clock = clock;
        this.limit = limit;
        this.listener = listener;
    }

    /** Adds a write (or merges it into the waiting one for the same key). */
    public synchronized void add(Op op) {
        Op old = pending.get(op.key());
        pending.put(op.key(), old == null ? op : old.merge(op));
    }

    /** Drops the waiting write for a key (it was read again from the database). */
    public Op cancel(String key) {
        Op op;
        synchronized (this) {
            heldBack.remove(key);
            op = pending.remove(key);
        }
        settle(key, Outcome.DROPPED);
        return op;
    }

    /**
     * Tells {@code then} what became of the write of this key that is queued or being written now: called once, on
     * the thread that wrote it, however many tries it takes. With no such write it is called at once with
     * {@link Outcome#SAVED}.
     */
    public void afterWritten(String key, Consumer<Outcome> then) {
        synchronized (this) {
            if (pending.containsKey(key)) {
                waiting.computeIfAbsent(key, k -> new ArrayList<>()).add(then);
                return;
            }
            if (key.equals(inFlight)) {
                flight.add(then);
                return;
            }
            // a refusal the listener has not finished with must not pass for a save, nor be acted on before it has
            // read what the database holds
            if (key.equals(refusing)) {
                askedMeanwhile.add(then);
                return;
            }
        }
        tell(List.of(then), Outcome.SAVED);
    }

    /** True while a write of this key is queued or being written: the database may not have it yet. */
    public synchronized boolean unsaved(String key) {
        return pending.containsKey(key) || key.equals(inFlight);
    }

    /** True if somebody waits for the queued write of a key, for example to hand out what it takes from a unit. */
    synchronized boolean awaited(String key) {
        return waiting.containsKey(key);
    }

    /** Tells everyone waiting for the queued write of a key. */
    void settle(String key, Outcome outcome) {
        List<Consumer<Outcome>> list;
        synchronized (this) {
            list = waiting.remove(key);
        }
        if (list != null) {
            tell(list, outcome);
        }
    }

    private void tell(List<Consumer<Outcome>> list, Outcome outcome) {
        for (Consumer<Outcome> c : list) {
            try {
                c.accept(outcome);
            } catch (RuntimeException e) {
                logger.warning("Carrying on after a write failed: " + e);
            }
        }
    }

    public synchronized int size() {
        return pending.size();
    }

    public synchronized boolean isEmpty() {
        return pending.isEmpty();
    }

    /** True when so many writes wait that new changes should be refused until the database catches up. */
    public synchronized boolean full() {
        return pending.size() >= limit;
    }

    /** True when the last write failed and the queue is waiting to try again. */
    public synchronized boolean failing() {
        return lastError != null;
    }

    /** Why the last write failed, or why a write is being refused; null when all is well. */
    public synchronized String lastError() {
        if (lastError != null) {
            return lastError;
        }
        heldBack.keySet().retainAll(pending.keySet());
        return heldBack.isEmpty() ? null : heldBack.values().iterator().next().error();
    }

    public synchronized long written() {
        return written;
    }

    public synchronized long refusedCount() {
        return refused;
    }

    public synchronized boolean has(String key) {
        return pending.containsKey(key);
    }

    /**
     * Writes everything waiting, in order. Returns at once if another thread is draining or the queue is pausing after
     * a failure. Returns true when the queue is empty afterwards.
     */
    public boolean drain() {
        return drain(false);
    }

    /**
     * Like {@link #drain()}, but with {@code force} it ignores the pauses after failures and waits for a drain
     * that is already running (used at shutdown and before a hand-over).
     *
     * <p>Each waiting write is tried at most once per drain. When the database can't be reached, the drain stops at
     * once (every other write would fail the same way) and the whole queue pauses. When the database refuses one
     * write for what is in it (a value too long for its column, a broken constraint …), only that write is held
     * back, with its own growing pause, and the others go on: one bad record never stops everything else from being
     * saved. Nothing is dropped either way.
     */
    public boolean drain(boolean force) {
        if (force) {
            drainLock.lock();
        } else if (!drainLock.tryLock()) {
            return false;
        }
        try {
            long now = clock.getAsLong();
            if (!force && now < retryAt) {
                return isEmpty();
            }
            List<String> round;
            synchronized (this) {
                round = new ArrayList<>(pending.keySet());
            }
            for (String key : round) {
                Op op;
                synchronized (this) {
                    Held held = heldBack.get(key);
                    if (!force && held != null && now < held.retryAt) {
                        continue;
                    }
                    op = pending.remove(key);
                    if (op != null) {
                        inFlight = key;
                        List<Consumer<Outcome>> w = waiting.remove(key);
                        flight = w == null ? new ArrayList<>() : w;
                    }
                }
                if (op == null) {
                    continue; // written or cancelled meanwhile
                }
                WriteResult result;
                try {
                    result = op.run();
                } catch (SQLException | RuntimeException e) {
                    if (rejectedForContent(e)) {
                        holdBack(op, e);
                        continue;
                    }
                    putBack(op);
                    failed(op, e);
                    return false;
                }
                List<Consumer<Outcome>> done;
                synchronized (this) {
                    done = flight;
                    flight = new ArrayList<>();
                    inFlight = null;
                    refusing = result == WriteResult.DONE ? null : key;
                    written++;
                    pauseMillis = 0;
                    retryAt = 0;
                    if (heldBack.remove(key) != null) {
                        logger.info("The database took the write it refused before (" + op.describe() + ").");
                    }
                    if (lastError != null) {
                        logger.info("Writing to the database works again; " + pending.size() + " waiting write(s) are being saved.");
                        lastError = null;
                        failuresSinceWarn = 0;
                    }
                }
                if (result != WriteResult.DONE) {
                    synchronized (this) {
                        refused++;
                    }
                    try {
                        listener.refused(op, result);
                    } catch (RuntimeException e) {
                        logger.warning("Handling a refused write (" + op.describe() + ") failed: " + e);
                    }
                    synchronized (this) {
                        refusing = null;
                        done.addAll(askedMeanwhile);
                        askedMeanwhile = new ArrayList<>();
                    }
                }
                tell(done, result == WriteResult.DONE ? Outcome.SAVED : Outcome.REFUSED);
            }
            return isEmpty();
        } finally {
            drainLock.unlock();
        }
    }

    /** A write the database refused for its content: when to try it again, and why it was refused. */
    private record Held(long retryAt, long pauseMillis, String error, long warnedAt) {
    }

    private final Map<String, Held> heldBack = new java.util.HashMap<>();

    /**
     * True when the database refused the write itself rather than being unreachable: SQL states 22 (bad data),
     * 23 (constraint) and 42 (syntax or access), SQLite's TOOBIG, CONSTRAINT and MISMATCH, or a check in the
     * code (an unchecked exception). Anything else (a lost or refused connection, a lock wait, a timeout …) is
     * taken as the database not working right now.
     */
    public static boolean rejectedForContent(Exception e) {
        if (e instanceof RuntimeException) {
            return true;
        }
        SQLException s = (SQLException) e;
        String state = s.getSQLState();
        if (state != null && (state.startsWith("22") || state.startsWith("23") || state.startsWith("42"))) {
            return true;
        }
        if (s.getClass().getName().equals("org.sqlite.SQLiteException")) {
            int code = s.getErrorCode() & 0xff;
            return code == 18 || code == 19 || code == 20;
        }
        return false;
    }

    /** Keeps a write the database refused for its content, merged with anything newer, and pauses only it. */
    private synchronized void holdBack(Op op, Exception e) {
        Op newer = pending.remove(op.key());
        Op merged = newer == null ? op : op.merge(newer);
        pending.put(merged.key(), merged);
        keepWaiting(op.key());
        long now = clock.getAsLong();
        Held before = heldBack.get(op.key());
        long pause = before == null ? FIRST_PAUSE_MILLIS : Math.min(MAX_PAUSE_MILLIS, before.pauseMillis * 2);
        long warnedAt = before == null ? Long.MIN_VALUE / 2 : before.warnedAt;
        if (now - warnedAt >= WARN_EVERY_MILLIS) {
            logger.warning("The database refused a write (" + op.describe() + "): " + e.getMessage() + ". It is kept and tried"
                    + " again; other writes go on.");
            warnedAt = now;
        }
        heldBack.put(op.key(), new Held(now + pause, pause, String.valueOf(e.getMessage()), warnedAt));
    }

    /** True when the waiting write for this key is one the database refused for its content and is held back. */
    public synchronized boolean heldBack(String key) {
        return pending.containsKey(key) && heldBack.containsKey(key);
    }

    /** Writes the database keeps refusing for their content (they stay waiting). */
    public synchronized int heldBackCount() {
        heldBack.keySet().retainAll(pending.keySet());
        return heldBack.size();
    }

    /** Puts a failed op back at the front, merged with anything for the same key that came in meanwhile. */
    private synchronized void putBack(Op op) {
        Op newer = pending.remove(op.key());
        Op merged = newer == null ? op : op.merge(newer);
        LinkedHashMap<String, Op> rest = new LinkedHashMap<>(pending);
        pending.clear();
        pending.put(merged.key(), merged);
        pending.putAll(rest);
        keepWaiting(op.key());
    }

    /** The write being tried didn't go through: whoever waited for it waits for the next try. */
    private synchronized void keepWaiting(String key) {
        if (!flight.isEmpty()) {
            waiting.computeIfAbsent(key, k -> new ArrayList<>()).addAll(0, flight);
        }
        flight = new ArrayList<>();
        inFlight = null;
    }

    private synchronized void failed(Op op, Exception e) {
        long now = clock.getAsLong();
        pauseMillis = pauseMillis == 0 ? FIRST_PAUSE_MILLIS : Math.min(MAX_PAUSE_MILLIS, pauseMillis * 2);
        retryAt = now + pauseMillis;
        lastError = String.valueOf(e.getMessage());
        failuresSinceWarn++;
        if (now - lastWarn >= WARN_EVERY_MILLIS) {
            logger.warning("Writing to the database failed (" + op.describe() + "): " + e.getMessage() + ". " + pending.size()
                    + " write(s) are kept and tried again"
                    + (failuresSinceWarn > 1 ? " (" + failuresSinceWarn + " failures since the last message)" : "") + ".");
            lastWarn = now;
            failuresSinceWarn = 0;
        }
    }

    /**
     * Keeps draining until the queue is empty or {@code timeoutMillis} has passed (waiting {@code pauseMillis} between
     * tries). Returns the writes still waiting.
     */
    public List<Op> flush(long timeoutMillis, long pauseBetweenMillis) {
        long end = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (!drain(true)) {
            if (System.nanoTime() >= end) {
                break;
            }
            try {
                Thread.sleep(Math.max(1, pauseBetweenMillis));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        synchronized (this) {
            return new ArrayList<>(pending.values());
        }
    }

    synchronized Map<String, Op> snapshot() {
        return new LinkedHashMap<>(pending);
    }
}
