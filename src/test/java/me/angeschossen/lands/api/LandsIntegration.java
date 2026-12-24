package me.angeschossen.lands.api;

import me.angeschossen.lands.api.land.Area;
import me.angeschossen.lands.api.player.LandPlayer;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** Test stand-in for the part of Lands' API that Ironroost-Arsenal's hook calls (never in the plugin jar). */
public interface LandsIntegration {
    static LandsIntegration of(Plugin plugin) {
        return StubState.current;
    }

    Area getArea(Location location);

    LandPlayer getLandPlayer(UUID playerUUID);
}
