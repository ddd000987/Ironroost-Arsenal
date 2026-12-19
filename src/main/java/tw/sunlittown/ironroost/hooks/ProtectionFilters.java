package tw.sunlittown.ironroost.hooks;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.target.FilterChain;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetFilter;

import java.util.Set;
import java.util.function.Supplier;

/**
 * The target rules that come from protection plugins and the world's own pvp setting, for turrets and drones alike:
 * no-PvP areas (checked where the unit fires from, where the shot lands and where the player stands), claimed
 * animals, WorldGuard regions a target group is kept out of, and town or land friends.
 */
public final class ProtectionFilters {

    public static final int ORDER_NO_PVP = 72, ORDER_CLAIMED_ANIMALS = 73, ORDER_REGIONS = 74, ORDER_RELATIONS = 75;

    private ProtectionFilters() {
    }

    /** Registers the rules; {@code hooks} gives the hooks in use now (they change on reload). */
    public static void register(FilterChain chain, Supplier<ProtectionHooks> hooks) {
        chain.register(new TargetFilter() {
            public String id() { return "no-pvp"; }
            public int order() { return ORDER_NO_PVP; }
            public boolean expensive() { return true; }
            public boolean safety() { return true; }
            public boolean allows(TargetContext c) {
                if (!(c.candidate() instanceof Player p)) {
                    return true;
                }
                Location impact = c.phase() == Phase.IMPACT ? c.from() : null;
                return hooks.get().pvpRefusal(c.shooter().owner(), c.origin(), impact, p.getLocation()) == null;
            }
        });
        chain.register(new TargetFilter() {
            public String id() { return "claimed-animals"; }
            public int order() { return ORDER_CLAIMED_ANIMALS; }
            public boolean expensive() { return true; }
            public boolean safety() { return true; }
            public boolean allows(TargetContext c) {
                return c.category() != TargetCategory.ANIMALS
                        || hooks.get().animalRefusal(c.shooter().owner(), c.candidate()) == null;
            }
        });
        chain.register(new TargetFilter() {
            public String id() { return "regions"; }
            public int order() { return ORDER_REGIONS; }
            public boolean expensive() { return true; }
            public boolean safety() { return true; }
            public boolean allows(TargetContext c) {
                if (c.category() == null) {
                    return true;
                }
                Set<String> excluded = c.shooter().targeting().excludedRegions(c.category());
                if (excluded.isEmpty()) {
                    return true;
                }
                if (!hooks.get().has("WorldGuard")) {
                    return true; // regions only exist with WorldGuard
                }
                if (excluded.contains("__global__")) {
                    return false;
                }
                Set<String> here = hooks.get().regionIds(c.candidate().getLocation());
                if (here == null) {
                    return false; // the regions can't be read now: play safe
                }
                for (String id : here) {
                    if (excluded.contains(id)) {
                        return false;
                    }
                }
                return true;
            }
        });
        chain.register(new TargetFilter() {
            public String id() { return "relations"; }
            public int order() { return ORDER_RELATIONS; }
            public boolean expensive() { return true; }
            public boolean allows(TargetContext c) {
                return !(c.candidate() instanceof Player p)
                        || hooks.get().relationRefusal(c.shooter().owner(), p.getUniqueId()) == null;
            }
        });
    }
}
