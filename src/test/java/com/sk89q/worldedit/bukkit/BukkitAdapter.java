package com.sk89q.worldedit.bukkit;

import com.sk89q.worldedit.util.Location;

/** Test stand-in for WorldEdit's Bukkit adapter (never in the plugin jar). */
public final class BukkitAdapter {
    private BukkitAdapter() {
    }

    public static Location adapt(org.bukkit.Location location) {
        return new Location(location.getBlockX());
    }
}
