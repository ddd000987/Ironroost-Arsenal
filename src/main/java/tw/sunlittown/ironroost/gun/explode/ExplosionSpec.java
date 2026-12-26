package tw.sunlittown.ironroost.gun.explode;

import tw.sunlittown.ironroost.gun.GunPart;
import tw.sunlittown.ironroost.gun.GunReader;
import tw.sunlittown.ironroost.gun.ShotEffects;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A gun's {@code explosion:} section (WeaponMechanics' {@code Explosion}, MIT, see NOTICE): the shape,
 * how exposure is worked out, the damage and knockback, when it goes off, and what it does to blocks. A gun without the
 * section has no explosion ({@link #NONE}).
 *
 * @param enabled      false = no explosion (the section is missing)
 * @param shape        the area covered
 * @param exposure     how much of it reaches each entity
 * @param damage       damage at full exposure (0 = the gun's {@code damage.base}, as WeaponMechanics'
 *                     {@code Base_Explosion_Damage} falls back to {@code Base_Damage})
 * @param damageType   the server's damage type (kill messages, blast protection): {@code minecraft:player_explosion}
 * @param knockback    how hard entities that were hurt are pushed away, times their exposure (0 = not at all)
 * @param fireTicks    ticks entities that were hurt burn for (0 = none)
 * @param ownerImmune  true = the thrower or shooter is never hurt by their own explosion
 * @param detonation   when it goes off
 * @param blocks       what it does to blocks (only when config.yml {@code guns.block-damage} is true)
 * @param explodeSounds vanilla sounds of the blast ({@code effects.explode.sounds})
 * @param particles     particles of the blast ({@code effects.explode.particles})
 * @param effects       effects given to whoever the blast reaches, for a share of their time equal to their exposure
 *                      (a flashbang)
 * @param cluster       bomblets thrown out when it goes off (a cluster grenade)
 * @param airstrike     it marks a spot instead of exploding: bombs of this explosion fall there
 * @param daze          what it does to the minds of mobs ({@code explosion.daze-mobs})
 * @param sight         effects for the players who see it go off ({@code explosion.sight})
 * @param fade          true = {@code effects} last a share of their time as large as the exposure; false = all of it
 * @param pulse         what it does to machines and a few creatures besides ({@code explosion.pulse})
 * @param light         how brightly it lights up what is around for a moment ({@code effects.explode.light}, 0 to 15)
 * @param turretDamage  what it does to turrets at its centre (negative = config.yml {@code health.from-explosions.damage})
 */
public record ExplosionSpec(boolean enabled, ExplosionShape shape, Exposure exposure, double damage, String damageType,
                            double knockback, int fireTicks, boolean ownerImmune, Detonation detonation,
                            BlockDamage blocks, List<ShotEffects.Sound> explodeSounds,
                            List<ShotEffects.Particle> particles, List<tw.sunlittown.ironroost.gun.EffectSpec> effects,
                            Cluster cluster, Airstrike airstrike, Daze daze, Sight sight, PulseSpec pulse, boolean fade, int light,
                            double turretDamage) {

    /**
     * Mobs the blast reaches stand still and forget their target.
     *
     * @param ticks  how long at full exposure (0 = not at all)
     * @param immune mobs (entity type names) that neither this nor the blast's effects do anything to
     * @param drones the same as {@code ticks} for other players' drones, which lose their target ({@code daze-drones})
     */
    public record Daze(int ticks, Set<String> immune, int drones) {
        public static final Daze NONE = new Daze(0, Set.of(), 0);
        static final List<String> BOSSES = List.of("ender_dragon", "wither", "warden");

        public Daze {
            immune = Set.copyOf(immune);
        }

        public boolean spares(org.bukkit.entity.LivingEntity e) {
            return !immune.isEmpty() && immune.contains(e.getType().name());
        }

        static Daze read(GunReader in, String path, String dronePath) {
            int drones = in.has(dronePath) ? seconds(in, dronePath) : 0;
            if (!in.has(path)) {
                return new Daze(0, Set.of(), drones);
            }
            Set<String> immune = new java.util.HashSet<>();
            for (String line : in.has(path + ".immune") ? in.strings(path + ".immune") : BOSSES) {
                String name = line.trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", "");
                try {
                    immune.add(org.bukkit.entity.EntityType.valueOf(name).name());
                } catch (IllegalArgumentException e) {
                    in.warn(path + ".immune", line, "is not a mob; skipped");
                }
            }
            return new Daze(seconds(in, path), immune, drones);
        }

        private static int seconds(GunReader in, String path) {
            return (int) Math.round(in.number(path + ".seconds", 5, 0, 60) * 20);
        }
    }

    /**
     * Effects, for their whole time, for the players who see the blast: near enough, with it in front of them and nothing
     * they can't see through in between. The rule is the game's own for a creaking that is looked at, with its three
     * points one above the other, so a blast on the ground isn't lost behind the edge of a slab.
     *
     * @param range   blocks from the blast (0 = nobody)
     * @param angle   degrees from the middle of their view
     * @param effects what they get
     */
    public record Sight(double range, double angle, List<tw.sunlittown.ironroost.gun.EffectSpec> effects) {
        public static final Sight NONE = new Sight(0, 0, List.of());
        private static final double[] HEIGHTS = {0, 0.5, 1};

        public Sight {
            effects = List.copyOf(effects);
        }

        public boolean enabled() {
            return range > 0 && !effects.isEmpty();
        }

        /** True if somebody looking from {@code eye} sees a blast at {@code at}. */
        public boolean seen(org.bukkit.Location eye, org.bukkit.util.Vector at, ExplosionWorld in) {
            org.bukkit.util.Vector from = eye.toVector();
            if (from.distanceSquared(at) > range * range) {
                return false;
            }
            double least = Math.cos(Math.toRadians(angle));
            for (double h : HEIGHTS) {
                org.bukkit.util.Vector point = at.clone().add(new org.bukkit.util.Vector(0, h, 0));
                org.bukkit.util.Vector to = point.clone().subtract(from);
                double far = to.length();
                if ((far < 1e-6 || eye.getDirection().dot(to) / far >= least) && !in.hidden(eye.getWorld(), from, point)) {
                    return true;
                }
            }
            return false;
        }

        static Sight read(GunReader in, String path) {
            return !in.has(path) ? NONE : new Sight(in.number(path + ".range", 24, 0, 64),
                    in.number(path + ".angle", 60, 1, 180), tw.sunlittown.ironroost.gun.EffectSpec.read(in, path + ".effects"));
        }
    }

    /** An explosion without effects, bomblets or airstrike. */
    public ExplosionSpec(boolean enabled, ExplosionShape shape, Exposure exposure, double damage, String damageType,
                         double knockback, int fireTicks, boolean ownerImmune, Detonation detonation,
                         BlockDamage blocks, List<ShotEffects.Sound> explodeSounds, List<ShotEffects.Particle> particles) {
        this(enabled, shape, exposure, damage, damageType, knockback, fireTicks, ownerImmune, detonation, blocks,
                explodeSounds, particles, List.of(), Cluster.NONE, Airstrike.NONE, Daze.NONE, Sight.NONE, PulseSpec.NONE, true, 0, -1);
    }

    /**
     * Bomblets a cluster grenade throws out when it goes off (WeaponMechanics' {@code Cluster_Bomb}, MIT): each
     * flies off upwards, all of them spread evenly around, bounces like its parent and goes off after its own fuse, as a smaller
     * explosion of the same kind (same exposure, damage type, protection and block rules; no bomblets of its own).
     *
     * @param count      bomblets thrown out (0 = none)
     * @param speed      blocks a second they are thrown at
     * @param delayTicks each bomblet's fuse, from when it is thrown out
     * @param radius     each bomblet's blast (a sphere)
     * @param damage     each bomblet's damage at full exposure (0 = the parent's)
     * @param turretDamage what each bomblet does to turrets at its centre
     */
    public record Cluster(int count, double speed, int delayTicks, double radius, double damage, double turretDamage) {
        public static final Cluster NONE = new Cluster(0, 0, 0, 0, 0, 0);

        public boolean enabled() {
            return count > 0;
        }
    }

    /**
     * An airstrike (WeaponMechanics' {@code Airstrike}, MIT): when the marker goes off, it doesn't explode; after
     * {@code delayTicks}, {@code bombs} bombs drop from {@code height} blocks above it, spread up to {@code radius}
     * blocks around it, in {@code layers} waves {@code ticksBetweenLayers} apart. Each bomb goes off where it lands as
     * this section's explosion (with the shooter's name and protection rules, like any blast).
     *
     * @param bombs              bombs a wave
     * @param layers             waves
     * @param ticksBetweenLayers ticks between two waves
     * @param delayTicks         ticks from the marker going off to the first wave
     * @param height             blocks above the marker the bombs start from
     * @param radius             blocks from the marker the bombs land at most (horizontally)
     * @param fallSpeed          blocks a second the bombs start falling at
     * @param particles          particles at the marker while the planes are on their way
     */
    public record Airstrike(int bombs, int layers, int ticksBetweenLayers, int delayTicks, double height, double radius,
                            double fallSpeed, List<ShotEffects.Particle> particles) {
        public static final Airstrike NONE = new Airstrike(0, 0, 0, 0, 0, 0, 0, List.of());

        public Airstrike {
            particles = List.copyOf(particles);
        }

        public boolean enabled() {
            return bombs > 0 && layers > 0;
        }
    }

    /** The explosion each bomblet of {@link #cluster} makes: a sphere, with its own fuse, and no bomblets of its own. */
    public ExplosionSpec bomblet() {
        return new ExplosionSpec(true, new ExplosionShape.Sphere(cluster.radius()), exposure,
                cluster.damage() > 0 ? cluster.damage() : damage, damageType, knockback, fireTicks, ownerImmune,
                new Detonation(Set.of(Trigger.SPAWN), Math.max(1, cluster.delayTicks())), blocks, explodeSounds,
                particles, effects, Cluster.NONE, Airstrike.NONE, daze, sight, pulse, fade, light, cluster.turretDamage());
    }

    /** The explosion each airstrike bomb makes where it lands: this one, going off on impact, without the airstrike. */
    public ExplosionSpec bomb() {
        return new ExplosionSpec(true, shape, exposure, damage, damageType, knockback, fireTicks, ownerImmune,
                new Detonation(Set.of(Trigger.BLOCK, Trigger.ENTITY), 1), blocks, explodeSounds, particles, effects,
                cluster, Airstrike.NONE, daze, sight, pulse, fade, light, turretDamage);
    }

    public static final String DEFAULT_DAMAGE_TYPE = "minecraft:player_explosion";

    /** When an explosion goes off (WeaponMechanics' {@code Detonation}). */
    public enum Trigger {
        /** When it is thrown or fired: a fuse ({@code delay-ticks} after the throw). */
        SPAWN,
        /** When it hits a block. */
        BLOCK,
        /** When it hits a living entity. */
        ENTITY
    }

    /**
     * @param triggers   what starts the countdown
     * @param delayTicks ticks from the trigger to the blast (at least 1)
     */
    public record Detonation(Set<Trigger> triggers, int delayTicks) {
        public Detonation {
            triggers = Set.copyOf(triggers);
        }

        public boolean on(Trigger t) {
            return triggers.contains(t);
        }
    }

    public static final ExplosionSpec NONE = new ExplosionSpec(false, new ExplosionShape.Sphere(3), Exposure.DEFAULT, 0,
            DEFAULT_DAMAGE_TYPE, 1, 0, false, new Detonation(Set.of(Trigger.BLOCK, Trigger.ENTITY), 1), BlockDamage.NONE,
            List.of(), List.of());

    public ExplosionSpec {
        explodeSounds = List.copyOf(explodeSounds);
        particles = List.copyOf(particles);
        effects = List.copyOf(effects);
        java.util.Objects.requireNonNull(cluster, "cluster");
        java.util.Objects.requireNonNull(airstrike, "airstrike");
        java.util.Objects.requireNonNull(daze, "daze");
        java.util.Objects.requireNonNull(sight, "sight");
        java.util.Objects.requireNonNull(pulse, "pulse");
    }

    public static final GunPart<ExplosionSpec> PART = new GunPart<>() {
        public Class<ExplosionSpec> type() {
            return ExplosionSpec.class;
        }

        public ExplosionSpec read(GunReader in) {
            if (!in.has("explosion")) {
                return NONE;
            }
            return ExplosionSpec.read(in);
        }
    };

    static ExplosionSpec read(GunReader in) {
        String p = "explosion.";
        String shapeName = in.string(p + "shape", "sphere").trim().toLowerCase(Locale.ROOT);
        ExplosionShape shape = switch (shapeName) {
            // the limits keep one explosion to some 20,000 blocks at most
            case "sphere" -> new ExplosionShape.Sphere(in.number(p + "radius", 4, 0.5, 16));
            case "cube" -> new ExplosionShape.Cube(in.number(p + "width", 6, 1, 32), in.number(p + "height", 6, 1, 32));
            case "parabola" -> new ExplosionShape.Parabola(in.number(p + "depth", 5, 0.5, 16),
                    in.number(p + "angle", 0.15, 0.05, 10));
            case "default" -> new ExplosionShape.Vanilla(in.number(p + "yield", 4, 0.1, 10),
                    in.integer(p + "rays", 16, 2, 16));
            default -> {
                in.warn(p + "shape", shapeName, "must be one of " + ExplosionShape.NAMES + "; using sphere");
                yield new ExplosionShape.Sphere(in.number(p + "radius", 4, 0.5, 16));
            }
        };
        String exposureName = in.string(p + "exposure", "default");
        Exposure exposure = Exposure.parse(exposureName);
        if (exposure == null) {
            in.warn(p + "exposure", exposureName, "must be default, optimized, distance or none; using default");
            exposure = Exposure.DEFAULT;
        }
        double damage = in.number(p + "damage", 0, 0, 10_000);
        String type = in.string(p + "damage-type", DEFAULT_DAMAGE_TYPE).trim();
        if (type.isEmpty()) {
            type = DEFAULT_DAMAGE_TYPE;
        }
        double knockback = in.number(p + "knockback", 1, 0, 10);
        int fire = in.integer(p + "fire-ticks", 0, 0, 20 * 60);
        boolean ownerImmune = in.bool(p + "owner-immune", false);

        Set<Trigger> triggers = java.util.EnumSet.noneOf(Trigger.class);
        if (in.bool(p + "detonation.on-spawn", false)) triggers.add(Trigger.SPAWN);
        if (in.bool(p + "detonation.on-block", !in.has(p + "detonation"))) triggers.add(Trigger.BLOCK);
        if (in.bool(p + "detonation.on-entity", !in.has(p + "detonation"))) triggers.add(Trigger.ENTITY);
        if (triggers.isEmpty()) {
            in.warn(p + "detonation", "none", "nothing sets the explosion off; using on-block and on-entity");
            triggers.add(Trigger.BLOCK);
            triggers.add(Trigger.ENTITY);
        }
        int delay = in.integer(p + "detonation.delay-ticks", 1, 1, 20 * 60);
        BlockDamage blocks = BlockDamage.read(in, p + "block-damage");
        List<tw.sunlittown.ironroost.gun.EffectSpec> effects = tw.sunlittown.ironroost.gun.EffectSpec.read(in, p + "effects");
        Cluster cluster = Cluster.NONE;
        if (in.has(p + "cluster")) {
            String c = p + "cluster.";
            cluster = new Cluster(in.integer(c + "count", 5, 0, 32), in.number(c + "speed", 8, 0.5, 60),
                    in.integer(c + "delay-ticks", 20, 1, 20 * 60), in.number(c + "radius", 2.5, 0.5, 16),
                    in.number(c + "damage", 0, 0, 10_000), in.number(c + "turret-damage", 10, 0, 10_000));
        }
        Airstrike airstrike = Airstrike.NONE;
        if (in.has(p + "airstrike")) {
            String a = p + "airstrike.";
            airstrike = new Airstrike(in.integer(a + "bombs", 6, 0, 32), in.integer(a + "layers", 1, 0, 10),
                    in.integer(a + "ticks-between-layers", 10, 1, 20 * 60), in.integer(a + "delay-ticks", 40, 1, 20 * 60),
                    in.number(a + "height", 40, 5, 200), in.number(a + "radius", 6, 0, 32),
                    in.number(a + "fall-speed", 20, 1, 100), ShotEffects.particles(in, a + "particles"));
            if (cluster.enabled() && airstrike.enabled()) {
                in.warn(p + "cluster", "with an airstrike", "each airstrike bomb throws out the bomblets when it lands");
            }
        }
        return new ExplosionSpec(true, shape, exposure, damage, type, knockback, fire, ownerImmune,
                new Detonation(triggers, delay), blocks, sounds(in, "effects.explode.sounds"),
                ShotEffects.particles(in, "effects.explode.particles"), effects, cluster, airstrike,
                Daze.read(in, p + "daze-mobs", p + "daze-drones"), Sight.read(in, p + "sight"), PulseSpec.read(in, p + "pulse"),
                in.bool(p + "effects-fade", true), in.integer("effects.explode.light", 0, 0, 15), -1);
    }

    private static List<ShotEffects.Sound> sounds(GunReader in, String path) {
        return in.has(path) ? ShotEffects.sounds(in, path)
                : List.of(new ShotEffects.Sound("minecraft:entity.generic.explode", 4f, 1f));
    }

    /**
     * What an explosion does to blocks ({@code explosion.block-damage}; WeaponMechanics' {@code Block_Damage} and
     * {@code Regeneration}). Nothing at all unless config.yml {@code guns.block-damage} is true (user decision D5),
     * and every block must still pass the protection plugins' build check.
     *
     * @param enabled        false = this gun never breaks blocks
     * @param breakByDefault true = blocks break unless listed as {@code cancel}; false = only blocks listed as
     *                       {@code break} do
     * @param modes          per material, true = break, false = never ({@code "BEDROCK cancel"}, {@code "GLASS break"})
     * @param dropChance     chance a broken block drops as an item; only without regeneration (a block that comes back
     *                       must not also have dropped)
     * @param regenerateAfter ticks before broken blocks start coming back (0 = never)
     * @param blocksPerStep  blocks that come back at a time
     * @param ticksPerStep   ticks between those steps
     */
    public record BlockDamage(boolean enabled, boolean breakByDefault, Map<String, Boolean> modes, double dropChance,
                              int regenerateAfter, int blocksPerStep, int ticksPerStep) {

        public static final BlockDamage NONE = new BlockDamage(false, false, Map.of(), 0, 0, 1, 1);

        public BlockDamage {
            modes = Map.copyOf(modes);
        }

        public boolean regenerates() {
            return regenerateAfter > 0;
        }

        /** True if this material may break (before protection). */
        public boolean breaks(String material) {
            Boolean m = modes.get(material);
            return m == null ? breakByDefault : m;
        }

        static BlockDamage read(GunReader in, String path) {
            if (!in.has(path)) {
                return NONE;
            }
            String p = path + ".";
            boolean enabled = in.bool(p + "enabled", true);
            String def = in.string(p + "default-mode", "break").trim().toLowerCase(Locale.ROOT);
            if (!def.equals("break") && !def.equals("cancel")) {
                in.warn(p + "default-mode", def, "must be break or cancel; using break");
                def = "break";
            }
            Map<String, Boolean> modes = new HashMap<>();
            for (String line : in.strings(p + "blocks")) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length != 2 || !(parts[1].equalsIgnoreCase("break") || parts[1].equalsIgnoreCase("cancel"))) {
                    in.warn(p + "blocks", line, "must be '<material> break' or '<material> cancel'; skipped");
                    continue;
                }
                modes.put(parts[0].toUpperCase(Locale.ROOT).replace("MINECRAFT:", ""), parts[1].equalsIgnoreCase("break"));
            }
            double drop = in.number(p + "drop-chance", 0, 0, 1);
            int after = in.integer(p + "regenerate.after-ticks", 0, 0, 20 * 60 * 60);
            int per = in.integer(p + "regenerate.blocks-per-step", 1, 1, 1000);
            int every = in.integer(p + "regenerate.ticks-per-step", 1, 1, 20 * 60);
            if (after > 0 && drop > 0) {
                in.warn(p + "drop-chance", drop, "blocks that regenerate never drop items (they would be doubled); using 0");
                drop = 0;
            }
            return new BlockDamage(enabled, def.equals("break"), modes, drop, after, per, every);
        }
    }
}
