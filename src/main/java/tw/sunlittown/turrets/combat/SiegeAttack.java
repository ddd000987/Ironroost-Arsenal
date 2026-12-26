package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.Impact;
import tw.sunlittown.ironroost.target.Categorizer;
import tw.sunlittown.ironroost.target.AirThreat;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.ProjectileLook;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Lobs a shell in an arc at each target. Where it lands, everything in {@code splash-radius} takes damage,
 * less towards the edge ({@code splash-falloff}). With {@code siege.direct} it is a shell shot straight at the target. A miss lands a few blocks away. Can break blocks if the
 * type file allows it (off by default).
 */
public final class SiegeAttack implements AttackBehavior {

    public static final String ID = "siege";
    private static final int MUZZLE_PARTICLES = 5;

    /** True for a weapon whose gun points straight at its target ({@code siege.direct}) instead of lobbing its bomb. */
    public static boolean direct(TurretType type) {
        return type != null && type.section() != null && type.section().getBoolean(ID + ".direct", false);
    }

    /** Who the blast hurts. */
    public enum Splash {
        /** Only the entity the shell was aimed at. */
        TARGET_ONLY,
        /** Anything this turret would be allowed to shoot (its settings, owner, trusted, peacekeeping…). */
        VALID_TARGETS,
        /**
         * Everything except the turret's friends (owner, trusted, town, pets), whatever the turret's own target
         * choices. Still keeps every safety rule: bypass-permission and creative/spectator players (per the targeting
         * settings), no-PvP areas, protection plugins and players that peacekeeping protects.
         */
        EVERYONE_EXCEPT_FRIENDS
    }

    public record Rules(Splash splash, Friends.Who friends, boolean direct, String muzzleParticle, double speed, int minFlightTicks, int maxFlightTicks,
                        double arcHeight, double missDistance, boolean breakBlocks, float blockPower, boolean setFire,
                        boolean damageTurrets, Visuals.ShellStyle shell, Visuals.BlastStyle blast) {
    }

    private final WorldBridge worlds;
    private final Visuals visuals;
    private final TargetSelector selector;
    private final Friends friends;
    private Map<String, Rules> rules = Map.of();
    private final java.util.Set<Shell> flying = new java.util.LinkedHashSet<>();
    private final java.util.function.LongSupplier clock;

    public SiegeAttack(WorldBridge worlds, Visuals visuals, TargetSelector selector, Friends friends,
                       java.util.function.LongSupplier clock) {
        this.clock = clock;
        this.worlds = worlds;
        this.visuals = visuals;
        this.selector = selector;
        this.friends = friends;
    }

    @Override
    public String id() {
        return ID;
    }

    public void load(Collection<TurretType> types, List<String> problems) {
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : types) {
            if (ID.equals(t.attack())) {
                m.put(t.id(), read(weapon(t), t.section() == null ? null : t.section().getConfigurationSection("siege"),
                        problems, "turrets/" + t.id() + ".siege"));
            }
        }
        rules = Map.copyOf(m);
    }

    public Rules rules(TurretType type) {
        Rules r = rules.get(type.id());
        return r != null ? r : read(weapon(type), null, new java.util.ArrayList<>(), "");
    }

    private static String weapon(TurretType type) {
        return type.weapon() == null ? type.id() : type.weapon().id();
    }

    static Rules read(String weaponId, ConfigurationSection s, List<String> problems, String where) {
        if (s == null) {
            s = new MemoryConfiguration();
        }
        int min = (int) Merge.clamp(s, "min-flight-ticks", 10, 1, 200, problems, where);
        int max = (int) Merge.clamp(s, "max-flight-ticks", 60, 1, 400, problems, where);
        if (max < min) {
            problems.add(where + ".max-flight-ticks: smaller than min-flight-ticks, using the same value");
            max = min;
        }
        ConfigurationSection shell = s.getConfigurationSection("shell");
        if (shell == null) {
            shell = new MemoryConfiguration();
        }
        ConfigurationSection blast = s.getConfigurationSection("blast");
        if (blast == null) {
            blast = new MemoryConfiguration();
        }
        String item = shell.getString("item", ProjectileLook.plainItem(weaponId));
        String itemModel = blankToNull(shell.getString("item-model", ""));
        return new Rules(
                Merge.choice(s, "splash-hits", Splash.VALID_TARGETS, problems, where),
                Friends.Who.read(s.getConfigurationSection("friends"), Friends.Who.DEFAULT),
                s.getBoolean("direct", false), s.getString("muzzle-particle", "NONE"),
                Merge.clamp(s, "speed", 0.8, 0.05, 10, problems, where),
                min, max,
                Merge.clamp(s, "arc-height", 4, 0, 32, problems, where),
                Merge.clamp(s, "miss-distance", 3, 0, 16, problems, where),
                s.getBoolean("break-blocks", false),
                (float) Merge.clamp(s, "block-power", 2, 0.1, 8, problems, where),
                s.getBoolean("set-fire", false),
                s.getBoolean("damage-turrets", false),
                new Visuals.ShellStyle(item, itemModel, ProjectileLook.ofTurret(weaponId, item, itemModel),
                        (float) Merge.clamp(shell, "scale", 0.6, 0.05, 4, problems, where + ".shell"),
                        shell.getString("trail-particle", "SMOKE")),
                new Visuals.BlastStyle(blast.getString("particle", "EXPLOSION"),
                        (int) Merge.clamp(blast, "particle-count", 3, 0, 100, problems, where + ".blast"),
                        blast.getString("sound", "minecraft:entity.generic.explode"),
                        (float) blast.getDouble("volume", 1.0), (float) blast.getDouble("pitch", 1.0)));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    @Override
    public int fire(FireContext ctx) {
        if (ctx.targets().isEmpty()) {
            return 0;
        }
        Rules r = rules(ctx.type());
        ctx.effects().shoot(ctx.type(), ctx.barrelEnd());
        visuals.particle(ctx.barrelEnd(), r.muzzleParticle(), MUZZLE_PARTICLES, 0.05);
        int onTarget = 0;
        for (LivingEntity target : ctx.targets()) {
            boolean hit = ctx.stats().accuracy() >= 1.0 || ctx.random().nextDouble() < ctx.stats().accuracy();
            // a lobbed bomb comes down at the target's feet; a shell shot straight at it hits its middle
            Location land = (r.direct() ? TargetSelector.aimPoint(target) : target.getLocation()).clone();
            if (!hit && r.missDistance() > 0) {
                double angle = ctx.random().nextDouble() * Math.PI * 2;
                double dist = r.missDistance() * (0.5 + ctx.random().nextDouble() * 0.5);
                land.add(Math.cos(angle) * dist, 0, Math.sin(angle) * dist);
            }
            if (hit) {
                onTarget++;
            }
            double distance = horizontal(ctx.muzzle(), land);
            int ticks = (int) Math.round(Math.max(r.minFlightTicks(), Math.min(r.maxFlightTicks(), distance / r.speed())));
            final Location at = land;
            Impact impact = new Impact(ctx.nextProjectile());
            Shell shell = new Shell(ctx.turret().owner(), ctx.barrelEnd().clone(), at, ticks, r.arcHeight(), clock.getAsLong());
            flying.add(shell);
            shell.shown = visuals.lob(shell.from, at, ticks, r.arcHeight(), r.shell(), () -> {
                if (flying.remove(shell)) {
                    land(ctx, r, target, at, impact);
                }
            });
            ctx.fired(); // paid for once launched, however many it hits where it lands
        }
        return onTarget;
    }

    /** The shells in the air, for guns that shoot them down. */
    public void each(java.util.function.Consumer<AirThreat> to) {
        flying.forEach(to);
    }

    /** One shell on its way; it moves as {@link Visuals#lob} shows it. */
    private final class Shell implements AirThreat {
        private final java.util.UUID owner;
        private final Location from;
        private final Location to;
        private final int ticks;
        private final double arc;
        private final long start;
        private Visuals.Shown shown;

        Shell(java.util.UUID owner, Location from, Location to, int ticks, double arc, long start) {
            this.owner = owner;
            this.from = from;
            this.to = to;
            this.ticks = Math.max(1, ticks);
            this.arc = arc;
            this.start = start;
        }

        public Kind kind() { return Kind.SHELL; }
        public Object key() { return this; }
        public java.util.UUID owner() { return owner; }

        public Location at() {
            double s = Math.clamp((clock.getAsLong() - start) / (double) ticks, 0, 1);
            return from.clone().add((to.getX() - from.getX()) * s, (to.getY() - from.getY()) * s + 4 * arc * s * (1 - s),
                    (to.getZ() - from.getZ()) * s);
        }

        public boolean comesNear(Location place, double radius) {
            return to.distanceSquared(place) <= radius * radius || at().distanceSquared(place) <= radius * radius;
        }

        public void shotDown() {
            if (flying.remove(this) && shown != null) {
                shown.remove();
            }
        }
    }

    private static double horizontal(Location a, Location b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** The shell lands (for tests and callers without a projectile of their own). */
    void land(FireContext ctx, Rules r, LivingEntity aimedAt, Location at) {
        land(ctx, r, aimedAt, at, new Impact(ctx.nextProjectile()));
    }

    /**
     * The shell lands: blast, splash damage, maybe broken blocks. Lands once; hurts each victim at
     * most once; does nothing if the turret that fired it is gone (removed, or a new generation of it). The shell was
     * paid for when it was launched, so nothing here costs or gives back ammo.
     */
    void land(FireContext ctx, Rules r, LivingEntity aimedAt, Location at, Impact impact) {
        if (!impact.land() || !ctx.sourceStillThere()) {
            return;
        }
        LevelStats stats = ctx.stats();
        double radius = Math.max(0.5, stats.extra("splash-radius", 3));
        double falloff = Math.max(0, Math.min(1, stats.extra("splash-falloff", 0.5)));
        String weaponId = ctx.type().weapon() != null ? ctx.type().weapon().id() : ID;
        visuals.blast(weaponId, at, radius, r.blast());
        boolean missed = true;
        for (LivingEntity e : worlds.nearby(at, radius)) {
            if (e.isDead() || !e.isValid()) {
                continue;
            }
            Location aim = TargetSelector.aimPoint(e);
            if (aim.getWorld() != null && at.getWorld() != null && !aim.getWorld().equals(at.getWorld())) {
                continue;
            }
            double d = Math.min(aim.distance(at), e.getLocation().distance(at));
            if (d > radius) {
                continue;
            }
            if (!impact.first(e.getUniqueId()) || !hurts(ctx, r, aimedAt, e, at)) {
                continue;
            }
            if (e == aimedAt) {
                missed = false;
            }
            double damage = stats.rollDamage(ctx.random()) * (1 - falloff * Math.min(1, d / radius));
            ctx.strike(e, damage, at);
        }
        if (missed && aimedAt.isValid()) {
            ctx.miss(aimedAt);
        }
        if ((r.breakBlocks() || r.setFire()) && at.getWorld() != null && worlds.isLoaded(new BlockPos(at.getWorld().getName(),
                at.getBlockX(), at.getBlockY(), at.getBlockZ()))) { // an explosion there would load the chunk
            TurretExplosion.run(r.damageTurrets(), () -> visuals.breakBlocks(at, r.blockPower(), r.breakBlocks(), r.setFire()));
        }
    }

    /**
     * Who the blast may hurt, checked again where it landed: even the aimed-at target must still pass the
     * rules there, and the widest splash still keeps every safety rule (no-PvP areas, protection plugins, game mode,
     * bypass, peacekeeping).
     */
    boolean hurts(FireContext ctx, Rules r, LivingEntity aimedAt, LivingEntity e, Location at) {
        return switch (r.splash()) {
            case TARGET_ONLY -> e == aimedAt && selector.allowed(ctx.turret(), ctx.type(), ctx.stats(), e, at, ctx.muzzle());
            case VALID_TARGETS -> selector.allowed(ctx.turret(), ctx.type(), ctx.stats(), e, at, ctx.muzzle());
            case EVERYONE_EXCEPT_FRIENDS -> Categorizer.of(e, ctx.type().targeting()) != null
                    && !friends.isFriend(new TurretShooter(ctx.turret(), ctx.type(), ctx.stats()), e, r.friends())
                    && selector.safe(ctx.turret(), ctx.type(), ctx.stats(), e, at, ctx.muzzle());
        };
    }

    /** For tests and other code: what this type's shells look like and do. */
    public Supplier<Map<String, Rules>> all() {
        return () -> rules;
    }
}
