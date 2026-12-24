package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.LocalPlayer;
import org.bukkit.entity.Player;

/** Test stand-in for the part of WorldGuard's API that Ironroost-Arsenal's bridge calls (never in the plugin jar). */
public class WorldGuardPlugin {
    private static final WorldGuardPlugin INSTANCE = new WorldGuardPlugin();

    public static WorldGuardPlugin inst() {
        return INSTANCE;
    }

    public LocalPlayer wrapPlayer(Player player) {
        java.util.UUID id = player.getUniqueId();
        return () -> id;
    }
}
