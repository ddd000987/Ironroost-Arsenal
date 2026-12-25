package tw.sunlittown.ironroost.target;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * Who counts as a unit's friend (healing units heal them; a wide splash spares them). Towns and lands come from
 * whichever plugins are installed (Towny, Lands); with none, only the owner, the trusted list and pets count.
 */
public final class Friends {

    /** Which kinds of friend count. */
    public record Who(boolean owner, boolean trusted, boolean sameTown, boolean sameNation, boolean allies,
                      boolean ownerPets, boolean allPlayers) {

        public static final Who DEFAULT = new Who(true, true, true, true, true, true, false);

        public static Who read(ConfigurationSection s, Who d) {
            if (s == null) {
                return d;
            }
            return new Who(s.getBoolean("owner", d.owner), s.getBoolean("trusted", d.trusted),
                    s.getBoolean("same-town", d.sameTown), s.getBoolean("same-nation", d.sameNation),
                    s.getBoolean("allies", d.allies), s.getBoolean("owner-pets", d.ownerPets),
                    s.getBoolean("all-players", d.allPlayers));
        }
    }

    /** Answers how two players stand with each other (every town and land plugin together). */
    public interface Relations {
        Relation relation(UUID owner, UUID other);

        Relations NONE = (a, b) -> Relation.NONE;
    }

    private final BiPredicate<UUID, UUID> trusts;
    private final Relations relations;
    private final BiPredicate<LivingEntity, UUID> tamedBy;

    /** @param trusts whether the first player has the second on their trusted list */
    public Friends(BiPredicate<UUID, UUID> trusts, Relations relations, BiPredicate<LivingEntity, UUID> tamedBy) {
        this.trusts = trusts;
        this.relations = relations;
        this.tamedBy = tamedBy;
    }

    public boolean isFriend(Shooter s, LivingEntity e, Who who) {
        if (e instanceof Player p) {
            return isFriend(s, p.getUniqueId(), who);
        }
        return who.ownerPets && tamedBy.test(e, s.owner());
    }

    /** The same for a player who may be offline. */
    public boolean isFriend(Shooter s, UUID id, Who who) {
        if (who.allPlayers) {
            return true;
        }
        if (id.equals(s.owner())) {
            return who.owner;
        }
        if (who.trusted && trusts.test(s.owner(), id)) {
            return true;
        }
        if (who.sameTown || who.sameNation || who.allies) {
            Relation r = relations.relation(s.owner(), id);
            return (r == Relation.SAME_TOWN && who.sameTown)
                    || (r == Relation.SAME_NATION && who.sameNation)
                    || (r == Relation.ALLY && who.allies);
        }
        return false;
    }
}
