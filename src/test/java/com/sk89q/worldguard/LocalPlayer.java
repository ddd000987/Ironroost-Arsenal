package com.sk89q.worldguard;

import com.sk89q.worldguard.protection.association.RegionAssociable;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public interface LocalPlayer extends RegionAssociable {
    /** Only in the test stand-in: who this is. */
    java.util.UUID id();
}
