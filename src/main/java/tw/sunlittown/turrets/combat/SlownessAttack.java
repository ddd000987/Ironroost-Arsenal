package tw.sunlittown.turrets.combat;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Hits like burst (usually for little or no damage) and slows what it hits. Each level sets
 * {@code slow-amplifier} (0 = Slowness I) and {@code slow-seconds}.
 */
public final class SlownessAttack implements AttackBehavior {

    public static final String ID = "slowness";

    public record Rules(String effect, boolean particles, boolean icon, boolean preferUnslowed) {
    }

    private final EntityActions actions;
    private Map<String, Rules> rules = Map.of();

    public SlownessAttack(EntityActions actions) {
        this.actions = actions;
    }

    @Override
    public String id() {
        return ID;
    }

    public void load(Collection<TurretType> types, List<String> problems) {
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : types) {
            if (ID.equals(t.attack())) {
                ConfigurationSection s = t.section() == null ? null : t.section().getConfigurationSection("slowness");
                if (s == null) {
                    s = new MemoryConfiguration();
                }
                m.put(t.id(), new Rules(s.getString("effect", "SLOWNESS").trim().toUpperCase(Locale.ROOT),
                        s.getBoolean("particles", true), s.getBoolean("show-icon", true),
                        s.getBoolean("prefer-unslowed", true)));
            }
        }
        rules = Map.copyOf(m);
    }

    public Rules rules(TurretType type) {
        return rules.getOrDefault(type.id(), new Rules("SLOWNESS", true, true, true));
    }

    @Override
    public List<LivingEntity> chooseTargets(TargetRequest req) {
        Rules r = rules(req.type());
        if (!r.preferUnslowed()) {
            return null;
        }
        int max = req.stats().maxTargets();
        List<LivingEntity> many = req.enemies().apply(Math.max(max, max * 4));
        List<LivingEntity> fresh = new ArrayList<>(), slowed = new ArrayList<>();
        int wanted = amplifier(req.stats());
        for (LivingEntity e : many) {
            (actions.effectLevel(e, r.effect()) >= wanted ? slowed : fresh).add(e);
        }
        fresh.addAll(slowed);
        return fresh.size() > max ? List.copyOf(fresh.subList(0, max)) : fresh;
    }

    static int amplifier(LevelStats s) {
        return (int) Math.max(0, Math.min(255, s.extra("slow-amplifier", 0)));
    }

    @Override
    public int fire(FireContext ctx) {
        if (ctx.targets().isEmpty()) {
            return 0;
        }
        Rules r = rules(ctx.type());
        int ticks = (int) Math.max(1, Math.round(ctx.stats().extra("slow-seconds", 3) * 20));
        int amp = amplifier(ctx.stats());
        ctx.effects().shoot(ctx.type(), ctx.barrelEnd());
        int hits = 0;
        for (LivingEntity target : ctx.targets()) {
            boolean hit = ctx.stats().accuracy() >= 1.0 || ctx.random().nextDouble() < ctx.stats().accuracy();
            ctx.effects().beam(ctx.type(), ctx.barrelEnd(), target, hit);
            ctx.fired(); // a shot that misses was still fired
            if (hit) {
                // a hit another plugin cancelled doesn't slow either (plan R07); a hit meant to do no damage does
                if (ctx.strike(target, ctx.stats().rollDamage(ctx.random()), ctx.muzzle()).effective()) {
                    if (target.isValid() && !target.isDead()) {
                        actions.potion(target, r.effect(), ticks, amp, r.particles(), r.icon());
                    }
                    hits++;
                }
            } else {
                ctx.miss(target);
            }
        }
        return hits;
    }
}
