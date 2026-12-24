package tw.sunlittown.turrets.combat;

import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.HealTargets;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Heals friends in range instead of attacking: the owner, trusted players, town mates and allies, the owner's
 * pets (the type file's {@code healing:} has the defaults, the turret's owner chooses in its menu). Its beam stays on the
 * most hurt one until they are well, and heals others in a circle around them too ({@link HealBeams}). Each level's
 * {@code heal} is what it gives back per cooldown, {@code heal-radius} how wide the circle is.
 */
public final class HealingAttack implements AttackBehavior {

    public static final String ID = "healing";

    public record Rules(HealTargets targets, double minMissingHealth, boolean lineOfSight, boolean healCreative,
                        double radius, double share, boolean hearts) {
        static final Rules DEFAULT = new Rules(HealTargets.DEFAULT, 1, true, false, 2.5, 0.5, true);
    }

    private final WorldBridge worlds;
    private final EntityActions actions;
    private final Friends friends;
    private final HealBeams beams;
    private Map<String, Rules> rules = Map.of();

    public HealingAttack(WorldBridge worlds, EntityActions actions, Friends friends, HealBeams beams) {
        this.worlds = worlds;
        this.actions = actions;
        this.friends = friends;
        this.beams = beams;
    }

    @Override
    public String id() {
        return ID;
    }

    public void load(Collection<TurretType> types, List<String> problems) {
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : types) {
            if (ID.equals(t.attack())) {
                ConfigurationSection s = t.section() == null ? null : t.section().getConfigurationSection("healing");
                if (s == null) {
                    s = new MemoryConfiguration();
                }
                String where = "turrets/" + t.id() + ".healing";
                m.put(t.id(), new Rules(HealTargets.read(s),
                        Merge.clamp(s, "min-missing-health", 1, 0, 1000, problems, where),
                        s.getBoolean("line-of-sight", true), s.getBoolean("heal-creative", false),
                        Merge.clamp(s, "heal-radius", 2.5, 0, 16, problems, where),
                        Merge.clamp(s, "circle-share", 0.5, 0, 1, problems, where), s.getBoolean("hearts", true)));
            }
        }
        rules = Map.copyOf(m);
    }

    public Rules rules(TurretType type) {
        return rules.getOrDefault(type.id(), Rules.DEFAULT);
    }

    @Override
    public tw.sunlittown.ironroost.target.Purpose purpose() {
        return tw.sunlittown.ironroost.target.Purpose.HEAL;
    }

    @Override
    public List<LivingEntity> chooseTargets(TargetRequest req) {
        Rules r = rules(req.type());
        Location muzzle = req.muzzle();
        double range = req.stats().range();
        Friends.Who who = r.targets().who(req.turret().data());
        List<LivingEntity> hurt = new ArrayList<>();
        for (LivingEntity e : worlds.nearby(muzzle, range)) {
            if (HealBeams.outOfPlay(e, r.healCreative())) {
                continue;
            }
            Location aim = TargetSelector.aimPoint(e);
            if (aim.getWorld() != null && muzzle.getWorld() != null && !aim.getWorld().equals(muzzle.getWorld())) {
                continue;
            }
            if (aim.distanceSquared(muzzle) > range * range) {
                continue;
            }
            // whoever is in the beam already stays there until they are well
            double least = req.held().contains(e) ? 0.01 : Math.max(0.01, r.minMissingHealth());
            if (actions.maxHealth(e) - e.getHealth() < least) {
                continue;
            }
            if (!friends.isFriend(new TurretShooter(req.turret(), req.type(), req.stats()), e, who)) {
                continue;
            }
            hurt.add(e);
        }
        Comparator<LivingEntity> order = Comparator.<LivingEntity, Boolean>comparing(e -> !req.held().contains(e))
                .thenComparingDouble(e -> e.getHealth() / Math.max(1, actions.maxHealth(e)));
        if (r.targets().on(HealTargets.Option.OWNER_FIRST, req.turret().data())) {
            order = Comparator.<LivingEntity, Boolean>comparing(e -> !e.getUniqueId().equals(req.turret().owner())).thenComparing(order);
        }
        hurt.sort(order);
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : hurt) {
            if (out.size() >= req.stats().maxTargets()) {
                break;
            }
            if (!r.lineOfSight() || worlds.clearLine(muzzle, e)) {
                out.add(e);
            }
        }
        return out;
    }

    /** Health the friend in the beam gets back each second. */
    public static double perSecond(LevelStats stats) {
        return stats.extra("heal", stats.damage()) * 20 / Math.max(1, stats.cooldownTicks());
    }

    /** How far the circle around them reaches, in blocks. */
    public static double radius(TurretType type, LevelStats stats) {
        ConfigurationSection s = type.section();
        return Math.clamp(stats.extra("heal-radius", s == null ? Rules.DEFAULT.radius()
                : s.getDouble("healing.heal-radius", Rules.DEFAULT.radius())), 0, 16);
    }

    @Override
    public int actionTicks(int cooldown) {
        return HealBeams.pulse(cooldown);
    }

    @Override
    public int fire(FireContext ctx) {
        if (ctx.targets().isEmpty()) {
            return 0;
        }
        Rules r = rules(ctx.type());
        LevelStats stats = ctx.stats();
        HealBeams.Pulse pulse = beams.pulse(new Emitter(ctx, r), ctx.targets(), new HealBeams.Beam(
                stats.extra("heal", stats.damage()), stats.cooldownTicks(),
                radius(ctx.type(), stats), r.share(), r.lineOfSight(), r.healCreative(),
                ctx.type().effects().particle(), r.hearts()));
        if (pulse.due()) {
            ctx.targets().forEach(e -> ctx.fired());
        }
        return pulse.healed();
    }

    /** The turret as the source of its beam. */
    private final class Emitter implements HealBeams.Source {
        private final FireContext ctx;
        private final TurretShooter shooter;
        private final Friends.Who who;

        Emitter(FireContext ctx, Rules r) {
            this.ctx = ctx;
            this.shooter = new TurretShooter(ctx.turret(), ctx.type(), ctx.stats());
            this.who = r.targets().who(ctx.turret().data());
        }

        public UUID unit() { return ctx.turret().id(); }
        public boolean there() { return ctx.sourceStillThere() && ctx.turret().settings().enabled(); }
        public Location front() { return ctx.barrelEnd(); }
        public Collection<LivingEntity> nearby(Location at, double radius) { return worlds.nearby(at, radius); }
        public boolean friend(LivingEntity e) { return friends.isFriend(shooter, e, who); }
        public boolean clear(LivingEntity from, LivingEntity to) {
            return worlds.clearLine(TargetSelector.aimPoint(from), to);
        }
        public double heal(LivingEntity friend, double amount) { return ctx.heal(friend, amount); }
        public void healed(LivingEntity friend, double amount, boolean critical) { ctx.healed(friend, amount, critical); }
        public void startSound() { ctx.effects().shoot(ctx.type(), ctx.barrelEnd()); }
        public void chime(LivingEntity friend) { ctx.effects().struck(ctx.type(), friend); }
        public void hum(int piece) { ctx.effects().hum(ctx.type(), ctx.barrelEnd(), piece); }
        public void stopSound() { ctx.effects().stopped(ctx.type(), ctx.barrelEnd()); }
    }
}
