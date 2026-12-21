package tw.sunlittown.turrets.platform;

import tw.sunlittown.turrets.model.BlockPos;

import java.util.UUID;

/**
 * What turrets need to know about towns. {@link TownyBridge} talks to Towny when it is installed;
 * {@link #NONE} is used when it isn't, and then every town rule simply does nothing.
 */
public interface TownBridge {

    enum Relation { NONE, SAME_TOWN, SAME_NATION, ALLY }

    /** True if a town plugin is installed (and was set up). */
    boolean active();

    /**
     * True while the town plugin is installed but its calls fail; it is tried again after a short wait.
     * Meanwhile its answers are unknown, so callers play safe instead of ignoring the town rules.
     */
    default boolean failing() {
        return false;
    }

    /** True if players can't fight each other at this block (for example a town with PvP off). */
    default boolean pvpOff(BlockPos pos) {
        return false;
    }

    /** An id for the town that owns this block, or null for wilderness. */
    String townAt(BlockPos pos);

    /** An id for the player's town, or null if they have none. */
    String townOf(UUID player);

    /** The player who personally owns the plot at this block, or null. */
    UUID plotOwner(BlockPos pos);

    /** How two players' towns stand with each other. */
    Relation relation(UUID a, UUID b);

    /**
     * May this player break the block at the spot (G05: a gun explosion breaking blocks)? Null while the town plugin's
     * calls fail or it can't answer (then nothing is broken).
     */
    default Boolean canDestroy(UUID player, org.bukkit.Location at) {
        return true;
    }

    TownBridge NONE = new TownBridge() {
        public boolean active() { return false; }
        public String townAt(BlockPos pos) { return null; }
        public String townOf(UUID player) { return null; }
        public UUID plotOwner(BlockPos pos) { return null; }
        public Relation relation(UUID a, UUID b) { return Relation.NONE; }
    };
}
