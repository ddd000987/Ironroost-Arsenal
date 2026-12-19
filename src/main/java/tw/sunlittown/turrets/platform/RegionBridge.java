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

    RegionBridge NONE = new RegionBridge() {
        public boolean active() { return false; }
        public boolean pvpOff(Location at) { return false; }
    };
}
