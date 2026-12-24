package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import tw.sunlittown.ironroost.hooks.ProtectionHook;
import tw.sunlittown.ironroost.target.Relation;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** The WorldGuard and Towny bridges seen as shared {@link ProtectionHook}s, plus whatever other hooks the server found. */
public final class BridgeHooks {

    private BridgeHooks() {
    }

    /**
     * The protection plugins' hooks. WorldGuard's and Towny's ask the platform's bridge each time, so they count only
     * while the bridge says the plugin is there.
     */
    public static List<ProtectionHook> of(Platform platform) {
        List<ProtectionHook> out = new ArrayList<>();
        out.add(worldGuard(platform::regions));
        out.add(towny(platform::towns));
        out.addAll(platform.protectionHooks());
        return out;
    }

    public static ProtectionHook worldGuard(Supplier<RegionBridge> bridge) {
        return new ProtectionHook() {
            RegionBridge regions() { RegionBridge r = bridge.get(); return r == null ? RegionBridge.NONE : r; }
            public String name() { return "WorldGuard"; }
            public boolean installed() { return regions().active(); }
            public Answer pvp(UUID owner, Location at) {
                RegionBridge regions = regions();
                boolean off = regions.pvpOff(at);
                if (regions.failing()) {
                    return Answer.UNKNOWN;
                }
                return off ? Answer.DENY : Answer.ALLOW;
            }
            public Answer build(UUID player, Location at) {
                Boolean ok = regions().canBuild(player, at);
                return ok == null ? Answer.UNKNOWN : ok ? Answer.ALLOW : Answer.DENY;
            }
            public Set<String> regionIds(Location at) { return regions().regionIds(at); }
            public boolean failing() { return regions().failing(); }
        };
    }

    public static ProtectionHook towny(Supplier<TownBridge> bridge) {
        return new ProtectionHook() {
            TownBridge towns() { TownBridge t = bridge.get(); return t == null ? TownBridge.NONE : t; }
            public String name() { return "Towny"; }
            public boolean installed() { return towns().active(); }
            public Answer pvp(UUID owner, Location at) {
                TownBridge towns = towns();
                if (towns.failing()) {
                    return Answer.UNKNOWN;
                }
                boolean off = towns.pvpOff(new BlockPos(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ()));
                if (towns.failing()) {
                    return Answer.UNKNOWN;
                }
                return off ? Answer.DENY : Answer.ALLOW;
            }
            public Answer build(UUID player, Location at) {
                Boolean ok = towns().canDestroy(player, at);
                return ok == null ? Answer.UNKNOWN : ok ? Answer.ALLOW : Answer.DENY;
            }
            public boolean hasTowns() { return true; }
            public Relation relation(UUID owner, UUID other) {
                return switch (towns().relation(owner, other)) {
                    case SAME_TOWN -> Relation.SAME_TOWN;
                    case SAME_NATION -> Relation.SAME_NATION;
                    case ALLY -> Relation.ALLY;
                    case NONE -> Relation.NONE;
                };
            }
            public boolean failing() { return towns().failing(); }
        };
    }
}
