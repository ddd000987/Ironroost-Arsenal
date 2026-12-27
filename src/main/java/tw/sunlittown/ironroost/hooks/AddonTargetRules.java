package tw.sunlittown.ironroost.hooks;

import org.bukkit.plugin.Plugin;
import tw.sunlittown.ironroost.api.TargetRule;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.target.Shooter;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetFilter;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;
import java.util.logging.Level;

/**
 * The {@link TargetRule}s other plugins added, as one filter for turrets and drones: any of them can spare a target. A rule
 * counts while its plugin is enabled. It keeps somebody safe, so blasts and targets picked by hand respect it too.
 */
public final class AddonTargetRules implements TargetFilter {

    public static final int ORDER = 80;

    private static final class Added {
        final Plugin plugin;
        final TargetRule rule;
        long lastLogged;
        boolean logged;

        Added(Plugin plugin, TargetRule rule) {
            this.plugin = plugin;
            this.rule = rule;
        }
    }

    private final List<Added> rules = new CopyOnWriteArrayList<>(); // a rule may add or remove one while it is asked
    private final LongSupplier clock;

    public AddonTargetRules(LongSupplier clock) {
        this.clock = clock;
    }

    /** False if the plugin isn't enabled. */
    public boolean add(Plugin plugin, TargetRule rule) {
        return plugin.isEnabled() && rules.add(new Added(plugin, rule));
    }

    /** The plugin was disabled: its rules go. */
    public void remove(Plugin plugin) {
        rules.removeIf(r -> r.plugin == plugin);
    }

    @Override
    public String id() {
        return "addon";
    }

    @Override
    public int order() {
        return ORDER;
    }

    @Override
    public boolean safety() {
        return true;
    }

    @Override
    public boolean allows(TargetContext c) {
        for (Added r : rules) {
            if (r.plugin.isEnabled() && !ask(r, c)) {
                return false;
            }
        }
        return true;
    }

    private boolean ask(Added r, TargetContext c) {
        Shooter s = c.shooter();
        try {
            return r.rule.mayAttack(new TargetRule.Attempt(s.ref().unitId(), s.owner(),
                    s.ref().kind() == UnitKind.TURRET ? UnitView.Kind.TURRET : UnitView.Kind.DRONE, s.typeId(), c.candidate(),
                    c.origin().clone(), s.range(), s.ordered(c.candidate())));
        } catch (Exception | LinkageError e) {
            long now = clock.getAsLong();
            if (!r.logged || now - r.lastLogged >= ProtectionHooks.WARN_EVERY_MILLIS) {
                r.logged = true;
                r.lastLogged = now;
                r.plugin.getLogger().log(Level.WARNING, "A target rule failed; the target is spared", e);
            }
            return false;
        }
    }
}
