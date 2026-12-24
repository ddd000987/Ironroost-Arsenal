package tw.sunlittown.ironroost.hooks;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.target.Relation;

import java.util.Set;
import java.util.UUID;

/**
 * One protection or town plugin (WorldGuard, Towny, Lands, GriefPrevention) as the shared target rules see it
 * (plan section 3.2 {@code ProtectionHook}). Each plugin is optional; its hook is only made when the plugin is
 * installed, and every call goes through reflection or the plugin's own classes kept inside its hook, so Ironroost-Arsenal
 * runs the same without it. Main thread only.
 *
 * <p>The hooks only let units decide early not to fire (and not to pay for a shot that would be cancelled). Damage
 * itself still goes through the server's damage events, where any protection plugin can cancel it.
 */
public interface ProtectionHook {

    /** A hook's answer. {@link #UNKNOWN} means the plugin's calls are failing right now. */
    enum Answer { ALLOW, DENY, UNKNOWN }

    /** The plugin's name as the server knows it (for example {@code WorldGuard}). */
    String name();

    /** True while the plugin is installed and set up (a hook may be kept while its plugin comes and goes). */
    default boolean installed() {
        return true;
    }

    /**
     * May a unit owned by {@code owner} hurt players at this spot (the plugin's PvP rules)? Most plugins answer for the
     * spot alone; Lands answers by the owner's role in the land.
     */
    Answer pvp(UUID owner, Location at);

    /** May a unit owned by {@code owner} hurt this animal where it stands (claimed land)? */
    default Answer harmAnimal(UUID owner, LivingEntity animal) {
        return Answer.ALLOW;
    }

    /**
     * May this player build at the spot, so that their gun explosion may break the block there (G05, plan 5.3)? Most
     * plugins answer with their own build check for the player.
     */
    default Answer build(UUID player, Location at) {
        return Answer.ALLOW;
    }

    /** The plugin's region ids at the spot (lower case), or null while that can't be told. */
    default Set<String> regionIds(Location at) {
        return Set.of();
    }

    /** True for plugins with towns or lands that people belong to together ({@link #relation}). */
    default boolean hasTowns() {
        return false;
    }

    /** How two players stand with each other in this plugin's towns or lands. */
    default Relation relation(UUID owner, UUID other) {
        return Relation.NONE;
    }

    /** True while the plugin's calls fail (its answers are unknown). */
    default boolean failing() {
        return false;
    }
}
