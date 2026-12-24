package tw.sunlittown.ironroost.target;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.metadata.MetadataValue;

import java.util.function.Predicate;

/** The target rules that come with the plugin. Each can be switched in config.yml or a type file. */
public final class BuiltinFilters {

    public static final String BYPASS_PERMISSION = "ironroost.arsenal.bypass";

    private BuiltinFilters() {
    }

    public static void registerAll(FilterChain chain, WorldView world) {
        chain.register(simple("valid", 0, true, c -> c.category() != null && !c.candidate().isDead() && c.candidate().isValid()));
        chain.register(simple("category", 10, false, c -> c.shooter().ordered(c.candidate())
                || c.shooter().targets(c.category())));
        chain.register(simple("owner", 20, false, BuiltinFilters::notOwnerOrPet));
        chain.register(simple("game-mode", 30, true, BuiltinFilters::gameModeAllows));
        chain.register(simple("bypass", 40, true, c -> !(c.shooter().targeting().bypassPermission()
                && c.candidate() instanceof Player p && p.hasPermission(BYPASS_PERMISSION))));
        chain.register(simple("invisible", 50, false, BuiltinFilters::visible));
        chain.register(simple("named", 60, false, c -> !(c.shooter().targeting().ignoreNamedMobs()
                && !(c.candidate() instanceof Player) && c.candidate().customName() != null)));
        chain.register(new TargetFilter() {
            public String id() { return "line-of-sight"; }
            public int order() { return 1000; }
            public boolean expensive() { return true; }
            public boolean appliesAt(Phase phase) { return phase != Phase.IMPACT; }
            public boolean allows(TargetContext c) {
                return !c.shooter().targeting().lineOfSight() || world.clearLine(c.from(), c.candidate());
            }
        });
    }

    static boolean notOwnerOrPet(TargetContext c) {
        var t = c.shooter().targeting();
        if (t.neverTargetOwner() && c.shooter().owner().equals(c.candidate().getUniqueId())) {
            return false;
        }
        return !(t.ignoreOwnerPets() && c.candidate() instanceof Tameable pet
                && c.shooter().owner().equals(pet.getOwnerUniqueId()));
    }

    static boolean gameModeAllows(TargetContext c) {
        if (!(c.candidate() instanceof Player p)) {
            return true;
        }
        GameMode m = p.getGameMode();
        if (m == GameMode.CREATIVE && c.shooter().targeting().ignoreCreative()) {
            return false;
        }
        return !(m == GameMode.SPECTATOR && c.shooter().targeting().ignoreSpectator());
    }

    static boolean visible(TargetContext c) {
        var t = c.shooter().targeting();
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

    /** A cheap filter for hurting someone. */
    public static TargetFilter simple(String id, int order, Predicate<TargetContext> test) {
        return simple(id, order, false, test);
    }

    /** A cheap filter for hurting someone; {@code safety} marks it as one no splash or manual target may skip. */
    public static TargetFilter simple(String id, int order, boolean safety, Predicate<TargetContext> test) {
        return new TargetFilter() {
            public String id() { return id; }
            public int order() { return order; }
            public boolean safety() { return safety; }
            public boolean allows(TargetContext c) { return test.test(c); }
        };
    }
}
