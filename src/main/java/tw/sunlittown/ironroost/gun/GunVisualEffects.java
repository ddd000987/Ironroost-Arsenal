package tw.sunlittown.ironroost.gun;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.reload.ActionType;
import tw.sunlittown.turrets.platform.FarParticles;
import tw.sunlittown.turrets.platform.Tracer;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded, native particle accents and tracers for gun firing (P18) and surface/explosion impacts (P19).
 * <p>
 * Purely cosmetic: never alters combat logic, configured trails, sounds, or item mechanics, and never spawns entities
 * or schedules tasks. Uses {@link Visuals#particle} for void-data particles and Bukkit's {@link World#spawnParticle}
 * for colored dust and block material particles.
 */
final class GunVisualEffects {

    /** Native muzzle flash particle (small and unobtrusive to keep aim clear). */
    static final String MUZZLE_FLASH_PARTICLE = "SMALL_FLAME";
    static final int MUZZLE_FLASH_COUNT = 1;
    static final double MUZZLE_FLASH_SPREAD = 0.025;

    /** Brass accent (#EDB654) for tiny casing ejection particles. */
    static final Color BRASS_COLOR = Color.fromRGB(0xED, 0xB6, 0x54);
    static final Particle.DustOptions BRASS_DUST = new Particle.DustOptions(BRASS_COLOR, 0.45f);
    static final int BRASS_EJECTION_COUNT = 2;

    /** Particles at most along a line drawn with a trail particle. */
    private static final int MAX_LINE_POINTS = 64;

    /** Block material impact caps (especially bounded for multi-pellet shotguns). */
    static final int SINGLE_BLOCK_IMPACT_COUNT = 3;
    static final int PELLET_BLOCK_IMPACT_COUNT = 1;
    static final int MAX_PELLET_IMPACTS_PER_SHOT = 4;
    static final int MAX_FLYING_IMPACTS_PER_TICK = 6;
    static final String FALLBACK_IMPACT_PARTICLE = "SMOKE";

    /** Compact explosion accent (#EF783C orange ember + tight flame/smoke). */
    static final Color BLAST_EMBER_COLOR = Color.fromRGB(0xEF, 0x78, 0x3C);
    static final Particle.DustOptions BLAST_EMBER_DUST = new Particle.DustOptions(BLAST_EMBER_COLOR, 0.9f);
    static final double SMALL_BLAST_RADIUS = 2.5;
    static final int COMPACT_BLAST_FLAME = 3;
    static final int COMPACT_BLAST_SMOKE = 3;
    static final int COMPACT_BLAST_EMBER = 2;
    static final int SMALL_BLAST_FLAME = 2;
    static final int SMALL_BLAST_SMOKE = 2;
    static final int SMALL_BLAST_EMBER = 1;

    private static final Map<Material, BlockData> BLOCK_DATA_CACHE = new ConcurrentHashMap<>();

    private GunVisualEffects() {
    }

    /** Abstraction over particle emission so effects use existing platform/Bukkit APIs and stay unit-testable. */
    interface Emitter {
        void particle(Location at, String name, int count, double spread);

        void dust(Location at, int count, double spreadX, double spreadY, double spreadZ, Particle.DustOptions options);

        void block(Location at, String materialName, int count, double spread, double speed);
    }

    /** An emitter whose particles and dust only these players see. */
    static Emitter emitter(Visuals visuals, List<Player> viewers) {
        Emitter all = emitter(visuals);
        return new Emitter() {
            @Override
            public void particle(Location at, String name, int count, double spread) {
                if (count > 0 && name != null && !name.isBlank()) {
                    visuals.particle(viewers, at, name, count, spread);
                }
            }

            @Override
            public void dust(Location at, int count, double spreadX, double spreadY, double spreadZ,
                             Particle.DustOptions options) {
                for (Player v : viewers) {
                    v.spawnParticle(Particle.DUST, at, count, spreadX, spreadY, spreadZ, 0.0, options);
                }
            }

            @Override
            public void block(Location at, String materialName, int count, double spread, double speed) {
                all.block(at, materialName, count, spread, speed);
            }
        };
    }

    /** Default emitter backed by {@link Visuals} and Bukkit's {@link World#spawnParticle}. */
    static Emitter emitter(Visuals visuals) {
        return new Emitter() {
            @Override
            public void particle(Location at, String name, int count, double spread) {
                if (visuals == null || at == null || at.getWorld() == null || count <= 0 || name == null || name.isBlank()) {
                    return;
                }
                visuals.particle(at, name, count, spread);
            }

            @Override
            public void dust(Location at, int count, double spreadX, double spreadY, double spreadZ,
                             Particle.DustOptions options) {
                if (at == null || at.getWorld() == null || count <= 0 || options == null) {
                    return;
                }
                at.getWorld().spawnParticle(Particle.DUST, at, count, spreadX, spreadY, spreadZ, 0.0, options);
            }

            @Override
            public void block(Location at, String materialName, int count, double spread, double speed) {
                if (at == null || at.getWorld() == null || count <= 0) {
                    return;
                }
                BlockData data = blockData(materialName);
                if (data != null) {
                    FarParticles.show(at.getWorld(), Particle.BLOCK, at, count, spread, spread, spread, speed, data, FarParticles.FAR);
                } else if (visuals != null) {
                    visuals.farParticle(at, FALLBACK_IMPACT_PARTICLE, 1, spread);
                }
            }
        };
    }

    /** True if the configured particle list has at least one active (non-empty, non-none, positive-count) entry. */
    static boolean hasActiveParticles(List<ShotEffects.Particle> particles) {
        if (particles == null || particles.isEmpty()) {
            return false;
        }
        for (ShotEffects.Particle p : particles) {
            if (p != null && p.count() > 0 && p.name() != null && !p.name().isBlank()
                    && !p.name().equalsIgnoreCase("none")) {
                return true;
            }
        }
        return false;
    }

    /** True if a projectile trail particle is configured and not suppressed. */
    static boolean trailEnabled(String trail) {
        return trail != null && !trail.isBlank() && !trail.equalsIgnoreCase("none");
    }

    /**
     * True if block material impact particles should play for this gun type: suppressed for melee/injections and for
     * guns that disable both shoot particles and projectile trails.
     */
    static boolean blockImpactEnabled(GunType type) {
        if (type == null) {
            return false;
        }
        if (MeleeSpec.of(type).enabled() || InjectionSpec.of(type).enabled()) {
            return false;
        }
        ShotEffects fx = type.part(ShotEffects.class);
        boolean shootFx = fx != null && hasActiveParticles(fx.shootParticles());
        boolean trailFx = trailEnabled(type.shoot().fire().projectile().trail());
        return shootFx || trailFx;
    }

    /**
     * The gun's own particles, a modest muzzle flash and tiny brass casing ejection particles, once per shot, where the
     * players of one {@link Muzzle.View} see the gun.
     */
    static void muzzleAndEjection(Emitter emitter, World world, Muzzle.View view, GunType type, ShotEffects fx,
                                  boolean explosive) {
        if (!hasActiveParticles(fx.shootParticles())) {
            return;
        }
        Location muzzle = view.start().toLocation(world);
        for (ShotEffects.Particle s : fx.shootParticles()) {
            emitter.particle(muzzle, s.name(), s.count(), s.spread());
        }
        if (fx.air()) {
            return;
        }
        emitter.particle(muzzle, MUZZLE_FLASH_PARTICLE, MUZZLE_FLASH_COUNT, MUZZLE_FLASH_SPREAD);
        if (!explosive && type.reload().action().type() != ActionType.REVOLVER) {
            emitter.dust(view.breech().toLocation(world), BRASS_EJECTION_COUNT, 0.04, 0.03, 0.04, BRASS_DUST);
        }
    }

    /**
     * Draws a bullet's line for the players of one view, from where they see it start to where it really ends:
     * a tracer, or {@code trail} as a particle at every block. Returns the ticks a tracer flies.
     */
    static int line(Visuals visuals, World world, Muzzle.View view, Vector end, Vector direction, String trail, int dots) {
        Vector way = end.clone().subtract(view.start());
        if (way.dot(direction) < 0.3) {
            return 0; // it landed before the muzzle: there is nothing to see
        }
        double length = way.length();
        int color = Tracer.color(trail);
        if (color < 0) {
            int points = (int) Math.min(MAX_LINE_POINTS, Math.ceil(length));
            Vector step = way.multiply(1.0 / points);
            Vector at = view.start().clone();
            String name = trail.toUpperCase(Locale.ROOT);
            for (int i = 0; i < points; i++) {
                visuals.particle(view.viewers(), at.add(step).toLocation(world), name, 1, 0);
            }
            return 0;
        }
        return Tracer.fly(visuals, view.viewers(), world, view.start(), end, color, dots);
    }

    /** Emits bounded block material particles slightly off the impacted block surface. */
    static void blockImpact(Emitter emitter, World world, BulletHit hit, Vector direction, int count) {
        if (emitter == null || world == null || hit == null || hit.isEntity() || hit.point() == null || count <= 0) {
            return;
        }
        Vector offset;
        if (hit.face() != null && hit.face().lengthSquared() > 1e-6) {
            offset = hit.face().clone().normalize().multiply(0.04);
        } else if (direction != null && direction.lengthSquared() > 1e-6) {
            offset = direction.clone().normalize().multiply(-0.04);
        } else {
            offset = new Vector(0, 0.04, 0);
        }
        Location at = hit.point().clone().add(offset).toLocation(world);
        int bounded = Math.min(count, SINGLE_BLOCK_IMPACT_COUNT);
        emitter.block(at, hit.block(), bounded, 0.06, 0.05);
    }

    /**
     * Compact explosion accent: tight flame, smoke and orange ember dust, respecting configured explosion particle
     * suppression and skipping non-damaging blasts (such as flashbangs).
     */
    static void explosionAccent(Emitter emitter, Location where, ExplosionSpec ex, double baseDamage) {
        if (emitter == null || where == null || where.getWorld() == null || ex == null) {
            return;
        }
        if (baseDamage <= 0 || !hasActiveParticles(ex.particles())) {
            return;
        }
        double radius = ex.shape().maxDistance();
        boolean small = radius <= SMALL_BLAST_RADIUS;
        int flames = small ? SMALL_BLAST_FLAME : COMPACT_BLAST_FLAME;
        int smokes = small ? SMALL_BLAST_SMOKE : COMPACT_BLAST_SMOKE;
        int embers = small ? SMALL_BLAST_EMBER : COMPACT_BLAST_EMBER;
        double spread = Math.max(0.20, Math.min(0.45, radius * 0.08));
        Location center = where.clone().add(0, 0.15, 0);

        emitter.particle(center, "FLAME", flames, spread);
        emitter.particle(center, "SMOKE", smokes, spread + 0.10);
        emitter.dust(center, embers, spread, spread * 0.7, spread, BLAST_EMBER_DUST);
    }

    static Material matchBlockMaterial(String materialName) {
        if (materialName == null || materialName.isBlank()) {
            return null;
        }
        String normalized = materialName.trim().toUpperCase(Locale.ROOT);
        if (normalized.startsWith("MINECRAFT:")) {
            normalized = normalized.substring("MINECRAFT:".length());
        }
        Material m = Material.matchMaterial(normalized);
        return m != null && m.isBlock() && !m.isAir() ? m : null;
    }

    private static BlockData blockData(String materialName) {
        if (Bukkit.getServer() == null) {
            return null;
        }
        Material m = matchBlockMaterial(materialName);
        if (m == null) {
            return null;
        }
        if (BLOCK_DATA_CACHE.size() > 256) {
            BLOCK_DATA_CACHE.clear();
        }
        try {
            return BLOCK_DATA_CACHE.computeIfAbsent(m, Material::createBlockData);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
