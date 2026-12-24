package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** The write queue on its own: order, merging, failures kept and retried with pauses, warnings at most once a minute. */
class WriteQueueTest {

    final AtomicLong clock = new AtomicLong(1_000);
    final List<String> ran = new ArrayList<>();
    final List<String> refused = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();
    final Logger logger = Logger.getLogger("WriteQueueTest-" + System.nanoTime());

    WriteQueue queue(int limit) {
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord r) {
                if (r.getLevel() == java.util.logging.Level.WARNING) {
                    warnings.add(r.getMessage());
                }
            }
            @Override public void flush() { }
            @Override public void close() { }
        });
        return new WriteQueue(logger, clock::get, limit, (op, result) -> refused.add(op.key() + "=" + result));
    }

    final class Op implements WriteQueue.Op {
        final String key;
        final String value;
        boolean failing;
        /** Refused for what it holds (a value too long for its column): SQL state 22001. */
        boolean bad;
        WriteResult result = WriteResult.DONE;

        Op(String key, String value) {
            this.key = key;
            this.value = value;
        }

        public String key() { return key; }
        public WriteResult run() throws SQLException {
            if (failing) {
                throw new SQLException("down", "08S01");
            }
            if (bad) {
                throw new SQLException("Data too long for column 'extra_key'", "22001");
            }
            ran.add(key + "=" + value);
            return result;
        }
        public WriteQueue.Op merge(WriteQueue.Op newer) {
            Op n = (Op) newer;
            Op m = new Op(key, value + "+" + n.value);
            m.failing = n.failing;
            m.bad = n.bad;
            return m;
        }
        public String describe() { return key; }
    }

    @Test
    void writesRunInOrderAndANewerWriteForTheSameUnitMergesInPlace() {
        WriteQueue q = queue(100);
        q.add(new Op("a", "1"));
        q.add(new Op("b", "1"));
        q.add(new Op("a", "2"));
        assertEquals(2, q.size());
        assertTrue(q.drain());
        assertEquals(List.of("a=1+2", "b=1"), ran);
    }

    @Test
    void aFailureKeepsEverythingAndPausesLongerEachTime() {
        WriteQueue q = queue(100);
        Op a = new Op("a", "1");
        a.failing = true;
        q.add(a);
        q.add(new Op("b", "1"));
        assertFalse(q.drain());
        assertTrue(q.failing());
        assertEquals(2, q.size());
        Op a2 = new Op("a", "2");
        a2.failing = true;
        q.add(a2);
        assertFalse(q.drain(), "paused for a second after the failure");
        assertEquals(List.of(), ran);
        clock.addAndGet(1_000);
        assertFalse(q.drain(), "the merged write still fails (the newer change came with it)");
        clock.addAndGet(1_000);
        assertFalse(q.drain(), "now paused for two seconds");
        assertEquals(1, warnings.size(), "one warning a minute, however often it fails: " + warnings);
        q.cancel("a");
        q.add(new Op("a", "3"));
        clock.addAndGet(5_000);
        assertTrue(q.drain());
        assertFalse(q.failing());
        assertEquals(List.of("b=1", "a=3"), ran);
    }

    @Test
    void oneWriteTheDatabaseRefusesDoesNotHoldUpTheOthers() {
        WriteQueue q = queue(100);
        Op bad = new Op("a", "1");
        bad.bad = true;
        q.add(bad);
        q.add(new Op("b", "1"));
        q.add(new Op("c", "1"));
        assertFalse(q.drain(), "the refused write is still waiting");
        assertEquals(List.of("b=1", "c=1"), ran, "the writes behind it are saved");
        assertEquals(1, q.size());
        assertEquals(1, q.heldBackCount());
        assertFalse(q.failing(), "the database works; one record is refused");
        assertTrue(q.lastError().contains("Data too long"), "/ars status can say why");
        assertEquals(1, warnings.size());

        q.add(new Op("d", "1"));
        assertFalse(q.drain());
        assertEquals(List.of("b=1", "c=1", "d=1"), ran, "the refused one waits for its own pause, new writes don't");

        clock.addAndGet(WriteQueue.FIRST_PAUSE_MILLIS);
        assertFalse(q.drain(), "tried again after its pause, still refused");
        assertEquals(1, warnings.size(), "said once a minute at most");

        q.add(new Op("a", "2")); // the turret changed again, and this time the record is fine
        clock.addAndGet(WriteQueue.MAX_PAUSE_MILLIS);
        assertTrue(q.drain(), "the newer record replaces the refused one and is saved");
        assertEquals("a=1+2", ran.getLast());
        assertEquals(0, q.heldBackCount());
        assertNull(q.lastError());
    }

    @Test
    void aWriteRefusedForItsContentSucceedsLaterAndIsForgotten() {
        WriteQueue q = queue(100);
        Op bad = new Op("a", "1");
        bad.bad = true;
        q.add(bad);
        assertFalse(q.drain());
        bad.bad = false; // e.g. the column was widened by the server owner
        assertTrue(q.drain(true), "a forced drain (shutdown, hand-over) ignores the pause");
        assertEquals(List.of("a=1"), ran);
        assertEquals(0, q.heldBackCount());
    }

    @Test
    void aLostConnectionStopsTheDrainAtOnce() {
        WriteQueue q = queue(100);
        Op a = new Op("a", "1");
        a.failing = true;
        q.add(a);
        Op b = new Op("b", "1");
        b.failing = true;
        q.add(b);
        assertFalse(q.drain());
        assertEquals(2, q.size());
        assertTrue(q.failing());
        assertEquals(1, warnings.size(), "one try, not one wait per waiting write while the database is down");
    }

    @Test
    void whatCountsAsARefusalOfTheContent() {
        assertTrue(WriteQueue.rejectedForContent(new SQLException("too long", "22001")));
        assertTrue(WriteQueue.rejectedForContent(new SQLException("duplicate", "23000")));
        assertTrue(WriteQueue.rejectedForContent(new IllegalArgumentException("bad revision")));
        assertFalse(WriteQueue.rejectedForContent(new SQLException("link failure", "08S01")));
        assertFalse(WriteQueue.rejectedForContent(new SQLException("lock wait timeout", "40001")));
        assertFalse(WriteQueue.rejectedForContent(new SQLException("pool timeout", "08001")));
        assertFalse(WriteQueue.rejectedForContent(new SQLException("no state")));
    }

    @Test
    void writesTheDatabaseRefusesGoToTheListener() {
        WriteQueue q = queue(100);
        Op stale = new Op("a", "1");
        stale.result = WriteResult.STALE;
        q.add(stale);
        q.add(new Op("b", "1"));
        assertTrue(q.drain());
        assertEquals(List.of("a=STALE"), refused);
        assertEquals(1, q.refusedCount());
        assertEquals(List.of("a=1", "b=1"), ran, "the next write isn't held up");
    }

    @Test
    void theQueueIsFullAtItsLimit() {
        WriteQueue q = queue(3);
        for (String k : List.of("a", "b", "c")) {
            Op o = new Op(k, "1");
            o.failing = true;
            q.add(o);
        }
        assertTrue(q.full());
        q.add(new Op("a", "2"));
        assertEquals(3, q.size(), "merging doesn't grow it");
    }

    @Test
    void flushWaitsForTheDatabaseUpToATimeLimit() {
        WriteQueue q = queue(10);
        Op a = new Op("a", "1");
        a.failing = true;
        q.add(a);
        long start = System.nanoTime();
        assertEquals(1, q.flush(300, 50).size(), "still down after the time limit");
        assertTrue(System.nanoTime() - start >= 250_000_000L);
        q.cancel("a");
        q.add(new Op("a", "2"));
        assertEquals(0, q.flush(300, 50).size());
    }
}
