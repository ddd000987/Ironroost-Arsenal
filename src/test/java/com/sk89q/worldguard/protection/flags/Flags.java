package com.sk89q.worldguard.protection.flags;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public final class Flags {
    public static final StateFlag PVP = new StateFlag();
    public static final StateFlag OTHER_EXPLOSION = new StateFlag();

    private Flags() {
    }
}
