package me.ryanhamshire.GriefPrevention;

import org.bukkit.Location;

import java.util.HashMap;
import java.util.Map;

public class DataStore {
    /** Claims by block column "x,z". */
    public final Map<String, Claim> claims = new HashMap<>();
    public RuntimeException failure;

    public synchronized Claim getClaimAt(Location location, boolean ignoreHeight, Claim cachedClaim) {
        if (failure != null) {
            throw failure;
        }
        return claims.get(location.getBlockX() + "," + location.getBlockZ());
    }
}
