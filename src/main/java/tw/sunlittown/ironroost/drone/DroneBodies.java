package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Entity;

import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * The world side of drones: the body a drone shows in the world (an armour stand wearing the drone's head on a real
 * server). Bodies are never saved with the world, carry the plugin's mark with the unit id and generation, and are
 * the only entities drone code ever removes. Main thread only.
 */
public interface DroneBodies {

    /**
     * How a drone looks. {@code headTexture} is a skin texture URL or empty; {@code material} is used without one;
     * {@code customModelData} is an optional {@code custom_model_data} string applied when wearing {@code PLAYER_HEAD}.
     */
    record Look(String headTexture, String material, Component name, String customModelData) {
        public Look(String headTexture, String material, Component name) {
            this(headTexture, material, name, "");
        }

        public Look {
            customModelData = customModelData == null ? "" : customModelData;
        }
    }

    /** The plugin's mark on a body. */
    record Tag(UUID unitId, long generation, UUID owner) {
    }

    /** One drone body in the world. */
    interface Body {
        /** Where it is now (a copy). */
        Location location();

        /** The point it shoots from and looks from. */
        Location eye();

        /** The middle of what players see of it, for effects on the drone itself. */
        default Location middle() {
            return eye();
        }

        /** Where its shots are seen to start. Only effects use this; hits and lines of sight start at {@link #eye}. */
        default Location front() {
            return eye();
        }

        /** False once it is gone from the world (removed, its chunk unloaded …). */
        boolean valid();

        /** Moves it (the location's yaw and pitch set where it faces). */
        void move(Location to);

        /** Turns its head towards a point, or back to level when null. */
        void lookAt(Location target);

        /** Takes it out of the world. Doing it twice does nothing. */
        void remove();

        /** The body's entity id (to recognise it in events). */
        UUID entityId();
    }

    /** Puts a body in the world, marked with the unit, generation and owner. Null if it can't (no world, chunk …). */
    Body spawn(Tag tag, Location at, Look look);

    /** True if nothing solid stands on the straight line between the points (both in the same world). */
    boolean clearPath(Location from, Location to);

    /** True if the block at the point is solid (a drone can't teleport its owner into it). */
    default boolean solid(Location at) {
        return false;
    }

    /**
     * Moves a player to a point (the teleport drone). False if it didn't happen: another plugin cancelled the
     * teleport, or there is no world.
     */
    default boolean teleport(org.bukkit.entity.Player player, Location to) {
        return false;
    }

    /** The mark of a drone body, or null if the entity isn't one. */
    Tag tagOf(Entity entity);

    /**
     * Removes the marked bodies in loaded worlds that no live drone owns ({@code alive} says which unit and generation
     * is out). Returns how many went. Entities without the plugin's mark are never touched.
     */
    int removeStray(BiPredicate<UUID, Long> alive);

    /** No drone bodies (a platform that can't show drones). */
    DroneBodies NONE = new DroneBodies() {
        public Body spawn(Tag tag, Location at, Look look) { return null; }
        public boolean clearPath(Location from, Location to) { return false; }
        public Tag tagOf(Entity entity) { return null; }
        public int removeStray(BiPredicate<UUID, Long> alive) { return 0; }
    };
}
