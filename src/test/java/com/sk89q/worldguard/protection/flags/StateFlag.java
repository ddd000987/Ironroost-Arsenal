package com.sk89q.worldguard.protection.flags;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public class StateFlag {
    public enum State { ALLOW, DENY }

    private final boolean allowedByDefault;

    StateFlag(boolean allowedByDefault) {
        this.allowedByDefault = allowedByDefault;
    }

    public State getDefault() {
        return allowedByDefault ? State.ALLOW : null;
    }
}
