package tw.sunlittown.turrets.platform;

import org.bukkit.Location;

/**
 * What turrets need to know about protected regions. {@link WorldGuardBridge} talks to WorldGuard when it is
 * installed; {@link #NONE} is used when it isn't, and then no place counts as a region with PvP off.
 */
public interface RegionBridge {

    /** True if a region plugin is installed (and was set up). */
    boolean active();

    /**
     * True if players can't fight each other at this spot. While the region plugin's calls fail, this
     * answers true, so turrets play safe and leave players alone until it works again.
     */
    boolean pvpOff(Location at);

    /** True while the region plugin's calls fail (then {@link #pvpOff} answers true). */
    default boolean failing() {
        return false;
    }

    /** The ids (lower case) of the regions at this spot, or null while they can't be read. */
    default java.util.Set<String> regionIds(Location at) {
        return java.util.Set.of();
    }

    /**
     * May this player build (and explosions go off) at the spot (G05: a gun explosion breaking blocks)? Null while the
     * region plugin's calls fail or it can't answer for this player (then nothing is broken).
     */
    default Boolean canBuild(java.util.UUID player, Location at) {
        return true;
    }

    RegionBridge NONE = new RegionBridge() {
        public boolean active() { return false; }
        public boolean pvpOff(Location at) { return false; }
    };
}
