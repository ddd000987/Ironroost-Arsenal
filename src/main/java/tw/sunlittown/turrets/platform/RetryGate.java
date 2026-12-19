package tw.sunlittown.turrets.platform;

import java.util.function.LongSupplier;

/**
 * Remembers that calls to another plugin failed, and when to try again. While it is closed, callers treat
 * the other plugin's answers as unknown and play safe (for example, refuse to place a turret) instead of
 * acting as if the other plugin weren't there.
 */
public final class RetryGate {

    private final LongSupplier clock;
    private final long waitMillis;
    private long retryAt = Long.MIN_VALUE;
    private boolean recovering;

    /**
     * @param clock      milliseconds (any steady clock)
     * @param waitMillis how long to wait after a failure before trying again
     */
    public RetryGate(LongSupplier clock, long waitMillis) {
        this.clock = clock;
        this.waitMillis = waitMillis;
    }

    /** True while calls should not be tried (a failure happened less than the wait ago). */
    public boolean closed() {
        return clock.getAsLong() < retryAt;
    }

    /**
     * Records a failure and closes the gate for the wait.
     *
     * @return true if this starts a new failure (the gate was open), so it is worth logging once
     */
    public boolean failed() {
        boolean fresh = !recovering;
        retryAt = clock.getAsLong() + waitMillis;
        recovering = true;
        return fresh;
    }

    /**
     * Records a successful call.
     *
     * @return true if this ends a failure (the other plugin works again), so it is worth logging once
     */
    public boolean succeeded() {
        boolean back = recovering;
        recovering = false;
        return back;
    }
}
