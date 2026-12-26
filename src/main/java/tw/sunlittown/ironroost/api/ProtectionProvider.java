package tw.sunlittown.ironroost.api;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

import java.util.Set;
import java.util.UUID;

/**
 * Another plugin's protection rules (claims, towns, arenas), followed by turrets, drones and guns like those of the
 * plugins Ironroost-Arsenal knows itself (API 1.2). Add it with {@link IronroostApi#registerProtection}. Every method is
 * called on the main thread, often, so it should answer from memory. An exception thrown by one counts as
 * {@link Answer#UNKNOWN} and is logged now and then.
 */
public interface ProtectionProvider {

    /** What the provider says: yes, no, or it can't tell right now (players aren't hurt then, nothing is broken). */
    enum Answer { ALLOW, DENY, UNKNOWN }

    /** How two players stand with each other; anything but {@code NONE} makes them friends who aren't shot. */
    enum Relation { NONE, SAME_TOWN, SAME_NATION, ALLY }

    /** Its name, taken once when it is added: what {@code required-plugins} and {@code /ars status} call it. */
    String name();

    /**
     * May a turret, drone or gun of {@code owner} hurt players at this spot? Asked for where the shot comes from, where
     * it lands and where the player stands.
     */
    Answer pvp(UUID owner, Location at);

    /** May {@code owner}'s turret, drone or explosion hurt this animal where it stands (claimed land)? */
    default Answer harmAnimal(UUID owner, LivingEntity animal) {
        return Answer.ALLOW;
    }

    /** May this player build at the spot, so that their gun explosion may break a block and their drone be set down there? */
    default Answer build(UUID player, Location at) {
        return Answer.ALLOW;
    }

    /** The ids of your regions at this spot, for {@code no-use-regions} and {@code excluded-regions} (case ignored). */
    default Set<String> regionIds(Location at) {
        return Set.of();
    }

    /** How {@code a} (the owner or shooter) and {@code b} stand with each other. */
    default Relation relation(UUID a, UUID b) {
        return Relation.NONE;
    }
}
