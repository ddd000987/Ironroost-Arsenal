package com.sk89q.worldguard.internal.platform;

import com.sk89q.worldguard.protection.regions.RegionContainer;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public interface WorldGuardPlatform {
    RegionContainer getRegionContainer();
}
