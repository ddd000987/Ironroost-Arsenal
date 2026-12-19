package tw.sunlittown.ironroost.store;

/** What became of one write. */
public enum WriteResult {
    /** Written. */
    DONE,
    /**
     * Not written: the stored revision isn't the one the write expected, so someone else (another server, or a
     * newer write) changed it first. The writer reads it again instead of overwriting.
     */
    STALE,
    /** Not written: the unit was removed (a removed unit is never brought back by a late write). */
    GONE
}
