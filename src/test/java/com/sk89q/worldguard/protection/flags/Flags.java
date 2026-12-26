package com.sk89q.worldguard.protection.flags;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public final class Flags {
    /** The defaults are WorldGuard's own (7.0): a flag without one has no state until a region sets it. */
    public static final StateFlag BLOCK_BREAK = new StateFlag(false);
    public static final StateFlag PVP = new StateFlag(false);
    public static final StateFlag OTHER_EXPLOSION = new StateFlag(true);

    private Flags() {
    }
}
