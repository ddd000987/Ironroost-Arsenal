package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * The world side of flying a drone by hand: the player really sits where the drone is, unseen, while a figure that looks
 * like them stands where they were. Main thread only.
 */
public interface DroneSeats {

    /**
     * Over how many ticks a player's game spreads each move of their eyes. It hears of one every tick, but two may come
     * between two of its own ticks and none between the next: with fewer than 4 the flight then visibly jerks. The view stays
     * one tick less than this behind.
     */
    int GLIDE_TICKS = 4;

    /** The keys a player holds down now. */
    record Keys(boolean forward, boolean backward, boolean left, boolean right, boolean up, boolean down) {
        public static final Keys NONE = new Keys(false, false, false, false, false, false);
    }

    /** One player at the controls. */
    interface Seat {
        /** False once something took them off it. */
        boolean taken();

        /** Moves their eyes to this point. */
        void move(Location eyes);

        /**
         * Their drone fires: they see the fire at one place in their view, wherever they fly and look meanwhile.
         * {@code seen}: about where that is now, and the way they look.
         */
        default void flash(UUID unit, Location seen, double size) {
        }

        /**
         * Their healing beam is on in this tick, up to {@code far} blocks along their crosshair; it keeps its place in their view,
         * too. False if they have no resource pack to see it with.
         */
        default boolean healBeam(float pitch, double far) {
            return false;
        }

        Keys keys();

        /** Where their own body stands. */
        Location home();

        /** Puts them back into their own body and undoes everything. Doing it twice does nothing. */
        void leave();
    }

    /** Puts a player on their drone, looking out from {@code eyes}. Null, with nothing changed, if it can't be done. */
    Seat board(Player p, Location eyes, DroneBodies.Body drone);

    /** True while this moves the player itself: such a teleport or getting off is no doing of anybody else. */
    boolean moving(UUID player);

    /** True while this puts the player back into their own body: nobody may keep them out of it. */
    boolean returning(UUID player);

    /** The player whose body this figure stands for, or null. */
    UUID standsFor(Entity e);

    /** A player who arrives and never got back into their body (the server crashed) is put where it was. */
    void bringHome(Player p);

    /** The player died: where their body was no longer matters. */
    void forgetHome(Player p);

    /** Nobody can fly drones by hand. */
    DroneSeats NONE = new DroneSeats() {
        public Seat board(Player p, Location eyes, DroneBodies.Body drone) { return null; }
        public boolean moving(UUID player) { return false; }
        public boolean returning(UUID player) { return false; }
        public UUID standsFor(Entity e) { return null; }
        public void bringHome(Player p) { }
        public void forgetHome(Player p) { }
    };
}
