package tw.sunlittown.ironroost.core;

/**
 * The plugin's one clock: a server tick counter that only goes up. Everything that waits a number of ticks
 * (scans, cooldowns, flights) reads this instead of keeping its own counter, so a reload or a slow tick never
 * leaves two parts of the plugin disagreeing about the time.
 *
 * <p>{@link tw.sunlittown.ironroost.IronroostCore} advances it once per server tick; tests advance it by hand.
 */
public final class GameClock {

    private long tick;

    /** The current tick, starting at 0 when the plugin starts. */
    public long now() {
        return tick;
    }

    /** Moves the clock one tick on. Called once per server tick on the main thread. */
    public void advance() {
        tick++;
    }

    /** Moves the clock several ticks on (tests only need this; the server always moves one at a time). */
    public void advance(long ticks) {
        if (ticks < 0) {
            throw new IllegalArgumentException("ticks must not be negative: " + ticks);
        }
        tick += ticks;
    }
}
