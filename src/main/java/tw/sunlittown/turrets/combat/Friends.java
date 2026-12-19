package tw.sunlittown.turrets.combat;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.rule.TrustedList;

import java.util.UUID;

/** Who counts as a turret's friend (healing turrets heal them; siege splash can spare them). */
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

    private final Platform platform;

    public Friends(Platform platform) {
        this.platform = platform;
    }

    public boolean isFriend(Turret t, LivingEntity e, Who who) {
        if (e instanceof Player p) {
            UUID id = p.getUniqueId();
            if (who.allPlayers) {
                return true;
            }
            if (id.equals(t.owner())) {
                return who.owner;
            }
            if (who.trusted && TrustedList.contains(t, id)) {
                return true;
            }
            if (who.sameTown || who.sameNation || who.allies) {
                TownBridge.Relation r = platform.towns().relation(t.owner(), id);
                return (r == TownBridge.Relation.SAME_TOWN && who.sameTown)
                        || (r == TownBridge.Relation.SAME_NATION && who.sameNation)
                        || (r == TownBridge.Relation.ALLY && who.allies);
            }
            return false;
        }
        return who.ownerPets && platform.actions().isTamedBy(e, t.owner());
    }
}
