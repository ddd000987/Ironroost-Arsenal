package tw.sunlittown.ironroost.api;

import java.util.UUID;

/**
 * A read-only picture of one turret or drone at the moment it was taken. Nothing changes when the unit changes later;
 * ask {@link IronroostApi} again for a fresh one.
 *
 * @param unitId    the unit's permanent id
 * @param owner     the player who owns it
 * @param kind      turret or drone
 * @param type      its type id (a file name in turrets/ or drones/, for example {@code burst} or {@code machine_gun})
 * @param level     its level (1 or more)
 * @param health    its health now (0 when destroyed or broken)
 * @param maxHealth its highest health at this level
 * @param ammo      the rounds it holds
 * @param capacity  the most rounds it can hold
 * @param active    a turret: placed on this server; a drone: out in the world now
 * @param server    the server it belongs to ({@code standalone} with SQLite); for a drone, the server its owner is on
 */
public record UnitView(UUID unitId, UUID owner, Kind kind, String type, int level, double health, double maxHealth,
                       long ammo, long capacity, boolean active, String server) {

    /** The two kinds of unit. */
    public enum Kind { TURRET, DRONE }
}
