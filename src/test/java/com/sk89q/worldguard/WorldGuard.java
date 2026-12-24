package com.sk89q.worldguard;

import com.sk89q.worldguard.internal.platform.WorldGuardPlatform;
import com.sk89q.worldguard.protection.regions.RegionContainer;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public final class WorldGuard {
    private static final WorldGuard INSTANCE = new WorldGuard();
    private final WorldGuardPlatform platform = () -> new RegionContainer();

    public static WorldGuard getInstance() {
        return INSTANCE;
    }

    public WorldGuardPlatform getPlatform() {
        return platform;
    }
}
