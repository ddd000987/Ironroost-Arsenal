package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.Impact;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A freezing beam: it hits its target at once and bursts there. Everything in {@code splash-radius} that the turret may
 * shoot takes damage (less towards the edge: {@code splash-falloff}), is slowed ({@code slow-amplifier}, 0 = Slowness I)
 * and gets the game's own Freezing effect, both for {@code slow-seconds}. Undead mobs can't freeze, so they are only
 * slowed.
 */
public final class FreezeAttack implements AttackBehavior {

    public static final String ID = "freeze";
    private static final String FREEZING = "FREEZING";
    /** Particles of the ring around a burst, per block of its radius. */
    private static final int RING_PER_BLOCK = 8;

    /**
     * @param effect    the potion effect that slows
     * @param freezing  also give the game's Freezing effect
     * @param burst     the particle in the middle of a burst
     * @param ring      the particle that shows how far a burst reaches
     */
    public record Rules(String effect, boolean freezing, boolean particles, boolean icon, boolean preferUnslowed,
                        String burst, int burstCount, String ring) {
    }

    private final WorldBridge worlds;
    private final Visuals visuals;
    private final TargetSelector selector;
    private final EntityActions actions;
    private Map<String, Rules> rules = Map.of();

    public FreezeAttack(WorldBridge worlds, Visuals visuals, TargetSelector selector, EntityActions actions) {
        this.worlds = worlds;
        this.visuals = visuals;
        this.selector = selector;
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
                m.put(t.id(), read(t.section() == null ? null : t.section().getConfigurationSection(ID), problems,
                        "turrets/" + t.id() + ": " + ID));
            }
        }
        rules = Map.copyOf(m);
    }

    private static Rules read(ConfigurationSection s, List<String> problems, String where) {
        if (s == null) {
            s = new MemoryConfiguration();
        }
        return new Rules(s.getString("effect", "SLOWNESS").trim().toUpperCase(Locale.ROOT),
                s.getBoolean("freezing", true), s.getBoolean("particles", true), s.getBoolean("show-icon", true),
                s.getBoolean("prefer-unslowed", true), s.getString("burst-particle", "SNOWFLAKE"),
                (int) Merge.clamp(s, "burst-count", 24, 0, 100, problems, where),
                s.getString("ring-particle", "SNOWFLAKE"));
    }

    public Rules rules(TurretType type) {
        Rules r = rules.get(type.id());
        return r != null ? r : read(null, new ArrayList<>(), "");
    }

    @Override
    public boolean freezes() {
        return true;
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

    /** How far a burst reaches from the middle of the target, in blocks. */
    public static double radius(LevelStats s) {
        return Math.max(0, Math.min(16, s.extra("splash-radius", 2)));
    }

    @Override
    public int fire(FireContext ctx) {
        if (ctx.targets().isEmpty()) {
            return 0;
        }
        Rules r = rules(ctx.type());
        ctx.effects().shoot(ctx.type(), ctx.barrelEnd());
        Impact volley = new Impact(ctx.nextProjectile()); // bursts next to each other hurt nobody twice
        int hits = 0;
        for (LivingEntity target : ctx.targets()) {
            boolean hit = ctx.stats().accuracy() >= 1.0 || ctx.random().nextDouble() < ctx.stats().accuracy();
            ctx.effects().beam(ctx.type(), ctx.barrelEnd(), target, hit);
            ctx.fired(); // a shot that misses was still fired
            if (hit) {
                hits += burst(ctx, r, target, volley);
            } else {
                ctx.miss(target);
            }
        }
        return hits;
    }

    /** The beam bursts in the middle of its target. Returns how many it hit. */
    private int burst(FireContext ctx, Rules r, LivingEntity target, Impact volley) {
        LevelStats stats = ctx.stats();
        Location at = TargetSelector.aimPoint(target).clone();
        double radius = radius(stats);
        double falloff = Math.max(0, Math.min(1, stats.extra("splash-falloff", 0.5)));
        show(r, at, target.getLocation(), radius);
        int hits = volley.first(target.getUniqueId()) && freeze(ctx, r, target, 1, ctx.muzzle()) ? 1 : 0;
        if (radius <= 0) {
            return hits;
        }
        for (LivingEntity e : worlds.nearby(at, radius)) {
            if (e == target || e.isDead() || !e.isValid()) {
                continue;
            }
            Location aim = TargetSelector.aimPoint(e);
            if (aim.getWorld() != null && at.getWorld() != null && !aim.getWorld().equals(at.getWorld())) {
                continue;
            }
            double d = Math.min(aim.distance(at), e.getLocation().distance(at));
            if (d <= radius && volley.first(e.getUniqueId())
                    && selector.allowed(ctx.turret(), ctx.type(), stats, e, at, ctx.muzzle())
                    && freeze(ctx, r, e, 1 - falloff * d / radius, at)) {
                hits++;
            }
        }
        return hits;
    }

    /** Hurts one victim and freezes it. False if the hit was refused. */
    private boolean freeze(FireContext ctx, Rules r, LivingEntity e, double share, Location from) {
        // a hit another plugin cancelled doesn't freeze either (plan R07); a hit meant to do no damage does
        if (!ctx.strike(e, ctx.stats().rollDamage(ctx.random()) * share, from).effective()) {
            return false;
        }
        if (e.isValid() && !e.isDead()) {
            int ticks = (int) Math.max(1, Math.round(ctx.stats().extra("slow-seconds", 3) * 20));
            actions.potion(e, r.effect(), ticks, amplifier(ctx.stats()), r.particles(), r.icon());
            if (r.freezing()) {
                actions.potion(e, FREEZING, ticks, 0, r.particles(), r.icon());
            }
        }
        return true;
    }

    /** A cloud in the middle and a ring at the target's feet as wide as the burst. */
    private void show(Rules r, Location at, Location feet, double radius) {
        visuals.particle(at, r.burst(), r.burstCount(), Math.max(0.3, radius / 3));
        int dots = (int) Math.round(radius * RING_PER_BLOCK);
        for (int i = 0; i < dots; i++) {
            double angle = Math.PI * 2 * i / dots;
            visuals.particle(feet.clone().add(Math.cos(angle) * radius, 0.15, Math.sin(angle) * radius), r.ring(), 1, 0);
        }
    }
}
