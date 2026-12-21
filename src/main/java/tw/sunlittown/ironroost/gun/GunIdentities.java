package tw.sunlittown.ironroost.gun;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Makes sure two gun items never share one id (plan 3.2), and so never one magazine: the magazine of the gun in hand is
 * kept in memory by id between shots. Each id is remembered with the last place it was seen in someone's hand. When it
 * turns up somewhere else while the item at the old place still carries it, the new one is a copy (a creative
 * middle-click, a duplication bug, an admin's copy command) and gets a new id.
 */
public final class GunIdentities {

    /** A slot of an online player. */
    public record Place(UUID player, int slot) {
    }

    private final Map<UUID, Place> seen = new HashMap<>();

    /**
     * A gun with {@code id} is in hand at {@code here}. Returns true if it may keep its id; false if it is a copy of a gun
     * still at the place the id was last seen ({@code stillThere} answers that) and must get a new one. Either way the id
     * the caller ends up with should be {@link #claim}ed.
     */
    public boolean mayKeep(UUID id, Place here, Predicate<Place> stillThere) {
        Place before = seen.get(id);
        return before == null || before.equals(here) || !stillThere.test(before);
    }

    /** Remembers {@code here} as the place of {@code id}. */
    public void claim(UUID id, Place here) {
        seen.put(id, here);
    }

    /** Forgets every id last seen with a player (they left). */
    public void forget(UUID player) {
        seen.values().removeIf(p -> p.player().equals(player));
    }

    public int size() {
        return seen.size();
    }
}
