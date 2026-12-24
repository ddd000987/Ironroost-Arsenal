package me.ryanhamshire.GriefPrevention;

import org.bukkit.World;

/** Test stand-in for the part of GriefPrevention that Ironroost-Arsenal's hook calls (never in the plugin jar). */
public class GriefPrevention {
    public static GriefPrevention instance;
    public DataStore dataStore = new DataStore();
    public boolean pvpRules = true;

    public boolean pvpRulesApply(World world) {
        return pvpRules;
    }

    public boolean claimIsPvPSafeZone(Claim claim) {
        return claim.pvpSafe;
    }
}
