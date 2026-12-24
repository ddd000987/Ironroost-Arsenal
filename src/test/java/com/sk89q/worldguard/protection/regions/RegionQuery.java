package com.sk89q.worldguard.protection.regions;

import com.sk89q.worldedit.util.Location;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.StateFlag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public class RegionQuery {
    /** Test state: region ids by block x (in any world), the x values where PvP is denied, and a failure to throw. */
    public static final Map<Integer, List<String>> REGIONS = new HashMap<>();
    public static final Set<Integer> NO_PVP = new HashSet<>();
    public static RuntimeException failure;
    /** Test state: "x|player uuid" pairs where that player may not build (any player when the uuid is "*"). */
    public static final Set<String> NO_BUILD = new HashSet<>();
    /** Test state: the flags the last build check was asked about. */
    public static StateFlag[] lastBuildFlags;

    public boolean testBuild(Location location, com.sk89q.worldguard.protection.association.RegionAssociable who,
                             StateFlag... flags) {
        if (failure != null) {
            throw failure;
        }
        lastBuildFlags = flags;
        String id = who instanceof LocalPlayer lp ? lp.id().toString() : "?";
        return !NO_BUILD.contains(location.x() + "|" + id) && !NO_BUILD.contains(location.x() + "|*");
    }

    public boolean testState(Location location, LocalPlayer player, StateFlag... flags) {
        if (failure != null) {
            throw failure;
        }
        return !NO_PVP.contains(location.x());
    }

    public ApplicableRegionSet getApplicableRegions(Location location) {
        if (failure != null) {
            throw failure;
        }
        List<ProtectedRegion> regions = new ArrayList<>();
        for (String id : REGIONS.getOrDefault(location.x(), List.of())) {
            regions.add(new ProtectedRegion(id));
        }
        return regions::iterator;
    }
}
