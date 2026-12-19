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
            ran.add(key + "=" + value);
            return result;
        }
        public WriteQueue.Op merge(WriteQueue.Op newer) {
            Op n = (Op) newer;
            Op m = new Op(key, value + "+" + n.value);
            m.failing = n.failing;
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
