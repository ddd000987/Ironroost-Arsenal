package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Someone who asks about a write while its refusal is still being handled must not hear that it was saved. */
class RefusedWaitersTest {

    @Test
    void aWriteBeingRefusedIsNotReportedAsSaved() {
        WriteQueue[] queue = new WriteQueue[1];
        List<WriteQueue.Outcome> heard = new ArrayList<>();
        queue[0] = new WriteQueue(Logger.getAnonymousLogger(), () -> 0, 10,
                (op, result) -> queue[0].afterWritten(op.key(), heard::add));
        queue[0].add(new WriteQueue.Op() {
            @Override public String key() { return "unit:1"; }
            @Override public WriteResult run() { return WriteResult.STALE; }
            @Override public WriteQueue.Op merge(WriteQueue.Op newer) { return newer; }
            @Override public String describe() { return "a refused write"; }
        });
        queue[0].drain(true);
        assertEquals(List.of(WriteQueue.Outcome.REFUSED), heard);
    }

    /** The listener reads what the database holds: nobody may act on the refusal before it has. */
    @Test
    void whoAsksDuringTheRefusalHearsOfItOnlyOnceItHasBeenHandled() {
        WriteQueue[] queue = new WriteQueue[1];
        List<String> order = new ArrayList<>();
        queue[0] = new WriteQueue(Logger.getAnonymousLogger(), () -> 0, 10, (op, result) -> {
            queue[0].afterWritten(op.key(), outcome -> order.add(outcome.name()));
            order.add("handled");
        });
        queue[0].add(new WriteQueue.Op() {
            @Override public String key() { return "unit:1"; }
            @Override public WriteResult run() { return WriteResult.STALE; }
            @Override public WriteQueue.Op merge(WriteQueue.Op newer) { return newer; }
            @Override public String describe() { return "a refused write"; }
        });
        queue[0].drain(true);
        assertEquals(List.of("handled", "REFUSED"), order);
    }
}
