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
 * A gun's {@code explosion:} section (G05, plan 5.3; WeaponMechanics' {@code Explosion}, MIT, see NOTICE): the shape,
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
 */
public record ExplosionSpec(boolean enabled, ExplosionShape shape, Exposure exposure, double damage, String damageType,
                            double knockback, int fireTicks, boolean ownerImmune, Detonation detonation,
                            BlockDamage blocks, List<ShotEffects.Sound> explodeSounds,
                            List<ShotEffects.Particle> particles) {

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
            case "sphere" -> new ExplosionShape.Sphere(in.number(p + "radius", 4, 0.5, 32));
            case "cube" -> new ExplosionShape.Cube(in.number(p + "width", 6, 1, 64), in.number(p + "height", 6, 1, 64));
            case "parabola" -> new ExplosionShape.Parabola(in.number(p + "depth", 5, 0.5, 32),
                    in.number(p + "angle", 0.15, 0.01, 10));
            case "default" -> new ExplosionShape.Vanilla(in.number(p + "yield", 4, 0.1, 16),
                    in.integer(p + "rays", 16, 2, 32));
            default -> {
                in.warn(p + "shape", shapeName, "must be one of " + ExplosionShape.NAMES + "; using sphere");
                yield new ExplosionShape.Sphere(in.number(p + "radius", 4, 0.5, 32));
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
        return new ExplosionSpec(true, shape, exposure, damage, type, knockback, fire, ownerImmune,
                new Detonation(triggers, delay), blocks, sounds(in, "effects.explode.sounds"),
                ShotEffects.particles(in, "effects.explode.particles"));
    }

    private static List<ShotEffects.Sound> sounds(GunReader in, String path) {
        return in.has(path) ? ShotEffects.sounds(in, path)
                : List.of(new ShotEffects.Sound("minecraft:entity.generic.explode", 4f, 1f));
    }

    /**
     * What an explosion does to blocks ({@code explosion.block-damage}; WeaponMechanics' {@code Block_Damage} and
     * {@code Regeneration}). Nothing at all unless config.yml {@code guns.block-damage} is true (user decision D5),
     * and every block must still pass the protection plugins' build check (plan 5.3).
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
