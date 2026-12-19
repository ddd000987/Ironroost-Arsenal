package tw.sunlittown.turrets.combat.filter;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.metadata.MetadataValue;
import tw.sunlittown.turrets.combat.FilterChain;
import tw.sunlittown.turrets.combat.TargetContext;
import tw.sunlittown.turrets.combat.TargetFilter;
import tw.sunlittown.turrets.platform.WorldBridge;

import java.util.function.Predicate;

/** The target rules that come with the plugin. Each can be switched in config.yml or a type file. */
public final class BuiltinFilters {

    public static final String BYPASS_PERMISSION = "sunlitturrets.bypass";

    private BuiltinFilters() {
    }

    public static void registerAll(FilterChain chain, WorldBridge worlds) {
        chain.register(simple("valid", 0, c -> c.category() != null && !c.candidate().isDead() && c.candidate().isValid()));
        chain.register(simple("category", 10, c -> c.turret().settings().targets(c.category())));
        chain.register(simple("owner", 20, BuiltinFilters::notOwnerOrPet));
        chain.register(simple("game-mode", 30, BuiltinFilters::gameModeAllows));
        chain.register(simple("bypass", 40, c -> !(c.type().targeting().bypassPermission()
                && c.candidate() instanceof Player p && p.hasPermission(BYPASS_PERMISSION))));
        chain.register(simple("invisible", 50, BuiltinFilters::visible));
        chain.register(simple("named", 60, c -> !(c.type().targeting().ignoreNamedMobs()
                && !(c.candidate() instanceof Player) && c.candidate().customName() != null)));
        chain.register(new TargetFilter() {
            public String id() { return "line-of-sight"; }
            public int order() { return 1000; }
            public boolean expensive() { return true; }
            public boolean allows(TargetContext c) {
                return !c.type().targeting().lineOfSight() || worlds.clearLine(c.muzzle(), c.candidate());
            }
        });
    }

    static boolean notOwnerOrPet(TargetContext c) {
        var t = c.type().targeting();
        if (t.neverTargetOwner() && c.turret().owner().equals(c.candidate().getUniqueId())) {
            return false;
        }
        return !(t.ignoreOwnerPets() && c.candidate() instanceof Tameable pet
                && c.turret().owner().equals(pet.getOwnerUniqueId()));
    }

    static boolean gameModeAllows(TargetContext c) {
        if (!(c.candidate() instanceof Player p)) {
            return true;
        }
        GameMode m = p.getGameMode();
        if (m == GameMode.CREATIVE && c.type().targeting().ignoreCreative()) {
            return false;
        }
        return !(m == GameMode.SPECTATOR && c.type().targeting().ignoreSpectator());
    }

    static boolean visible(TargetContext c) {
        var t = c.type().targeting();
        if (t.ignoreInvisible() && c.candidate().isInvisible()) {
            return false;
        }
        if (t.ignoreVanished() && c.candidate() instanceof Player p && p.hasMetadata("vanished")) {
            for (MetadataValue v : p.getMetadata("vanished")) {
                if (v.asBoolean()) {
                    return false;
                }
            }
        }
        return true;
    }

    public static TargetFilter simple(String id, int order, Predicate<TargetContext> test) {
        return new TargetFilter() {
            public String id() { return id; }
            public int order() { return order; }
            public boolean allows(TargetContext c) { return test.test(c); }
        };
    }
}
