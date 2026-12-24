package com.sk89q.worldguard.protection.regions;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public class RegionContainer {
    public RegionQuery createQuery() {
        return new RegionQuery();
    }
}
