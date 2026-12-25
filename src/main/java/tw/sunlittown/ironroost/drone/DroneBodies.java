package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import tw.sunlittown.ironroost.target.Gunsight;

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

        /**
         * Where its gun throws out empty cases, looking the way they go; null for a drone that isn't shown with such a gun.
         * Only for what players see.
         */
        default Location breech() {
            return null;
        }

        /** It fired a shot: what moves on its gun starts moving. Only for what players see. */
        default void fired() {
        }

        /** False once it is gone from the world (removed, its chunk unloaded …). */
        boolean valid();

        /** Moves it (the location's yaw and pitch set where it faces). */
        void move(Location to);

        /** False: it has lost its power, so its rotors stand still; true: they turn again. */
        default void power(boolean on) {
        }

        /** Called every tick instead of {@link #lookAt} while it has no power: it levels out and moves no more. */
        default void still() {
            lookAt(null);
        }

        /** Turns its head towards a point, or back to level when null. */
        void lookAt(Location target);

        /** How far from where it looks now a point is, in degrees. */
        default double off(Location target) {
            Location eye = eye(), at = location();
            Location wanted = Flight.facing(eye, target);
            return Gunsight.apart(at.getYaw(), at.getPitch(), wanted.getYaw(), wanted.getPitch());
        }

        /** Takes it out of the world. Doing it twice does nothing. */
        void remove();

        /** The entity mobs may go for, or null. */
        default org.bukkit.entity.LivingEntity entity() {
            return null;
        }

        /** What players see of it. */
        default java.util.Collection<Entity> parts() {
            return java.util.List.of();
        }

        /** The body's entity id (to recognise it in events). */
        UUID entityId();
    }

    /** Puts a body in the world, marked with the unit, generation and owner. Null if it can't (no world, chunk …). */
    Body spawn(Tag tag, Location at, Look look);

    /**
     * Puts a drone that is nobody's on the ground at {@code at}, standing or, {@code broken}, tipped over. Marked with
     * {@link LooseDrones#GENERATION}. Null if it can't.
     */
    default Body lay(Tag tag, Location at, Look look, boolean broken) {
        return spawn(tag, at, look);
    }

    /** The ground straight below a point, or null if there is only the void or lava. */
    default Location floor(Location from) {
        return from.clone();
    }

    /** True if nothing solid stands on the straight line between the points (both in the same world). */
    boolean clearPath(Location from, Location to);

    /** True if no block a drone would bump into is on the straight line (plants, water and open air are no hindrance). */
    default boolean room(Location from, Location to) {
        return clearPath(from, to);
    }

    /**
     * As far as a drone gets from {@code from} by {@code step}: it slides along what is in its way. Doesn't leave what is
     * loaded or the world's border.
     */
    default Location glide(Location from, org.bukkit.util.Vector step) {
        Location to = from.clone().add(step);
        return room(from, to) ? to : from.clone();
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
