package tw.sunlittown.ironroost.gun;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.reload.ActionType;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded, native particle accents for gun firing (P18) and surface/explosion impacts (P19).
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

    /** Sparse tracer settings for automatic fire. */
    static final String TRACER_PARTICLE = "END_ROD";
    static final int AUTO_TRACER_INTERVAL = 3;
    static final double TRACER_START_OFFSET = 2.5;
    static final double TRACER_SPACING = 5.0;
    static final int MAX_TRACER_POINTS = 8;
    static final int MAX_FLYING_TRACER_POINTS_PER_TICK = 2;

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

    private static final Vector WORLD_UP = new Vector(0, 1, 0);
    private static final Map<Material, BlockData> BLOCK_DATA_CACHE = new ConcurrentHashMap<>();

    private GunVisualEffects() {
    }

    /** Abstraction over particle emission so effects use existing platform/Bukkit APIs and stay unit-testable. */
    interface Emitter {
        void particle(Location at, String name, int count, double spread);

        void dust(Location at, int count, double spreadX, double spreadY, double spreadZ, Particle.DustOptions options);

        void block(Location at, String materialName, int count, double spread, double speed);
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
                    at.getWorld().spawnParticle(Particle.BLOCK, at, count, spread, spread, spread, speed, data);
                } else if (visuals != null) {
                    visuals.particle(at, FALLBACK_IMPACT_PARTICLE, 1, spread);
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
     * Modest muzzle flash and tiny brass casing ejection particles, emitted once per shot.
     * Offset down and to the weapon hand's side, where the pack's models have their muzzle in first person (at the
     * default field of view), which also keeps aim clear.
     */
    static void muzzleAndEjection(Emitter emitter, Location eye, Hand hand, GunType type, ShotEffects fx,
                                  boolean explosive, boolean melee, boolean injection, boolean consumedItem) {
        if (emitter == null || eye == null || eye.getWorld() == null || type == null || fx == null) {
            return;
        }
        if (melee || injection || consumedItem || !hasActiveParticles(fx.shootParticles())) {
            return;
        }
        Vector forward = safeDirection(eye.getDirection());
        Vector right = rightOf(forward);
        Vector up = right.clone().crossProduct(forward).normalize();
        double side = hand == Hand.OFF ? -1.0 : 1.0;

        Location muzzle = eye.clone()
                .add(forward.clone().multiply(0.75))
                .add(right.clone().multiply(0.28 * side))
                .add(up.clone().multiply(-0.17));
        emitter.particle(muzzle, MUZZLE_FLASH_PARTICLE, MUZZLE_FLASH_COUNT, MUZZLE_FLASH_SPREAD);

        if (!explosive && type.reload().action().type() != ActionType.REVOLVER) {
            Location breech = eye.clone()
                    .add(forward.clone().multiply(0.42))
                    .add(right.clone().multiply(0.34 * side))
                    .add(up.clone().multiply(-0.10));
            emitter.dust(breech, BRASS_EJECTION_COUNT, 0.04, 0.03, 0.04, BRASS_DUST);
        }
    }

    /** True when an automatic-fire shot should emit a sparse tracer accent. */
    static boolean shouldEmitAutoTracer(FireMode mode, String trail, int autoShotNumber) {
        return mode == FireMode.AUTO && trailEnabled(trail) && autoShotNumber > 0
                && autoShotNumber % AUTO_TRACER_INTERVAL == 0;
    }

    /**
     * Emits sparse tracer points along {@code from -> to}, starting {@link #TRACER_START_OFFSET} blocks past the
     * shooter so aim remains unobstructed. Returns the number of particles emitted.
     */
    static int autoTracerSegment(Emitter emitter, World world, Vector from, Vector to,
                                 double distanceAlreadyFlown, int maxPoints) {
        if (emitter == null || world == null || from == null || to == null || maxPoints <= 0) {
            return 0;
        }
        Vector delta = to.clone().subtract(from);
        double len = delta.length();
        if (len < 1e-6) {
            return 0;
        }
        double totalEnd = distanceAlreadyFlown + len;
        if (totalEnd < TRACER_START_OFFSET) {
            return 0;
        }
        double firstTotal;
        if (distanceAlreadyFlown < TRACER_START_OFFSET) {
            firstTotal = TRACER_START_OFFSET;
        } else {
            double steps = Math.floor((distanceAlreadyFlown - TRACER_START_OFFSET) / TRACER_SPACING) + 1.0;
            firstTotal = TRACER_START_OFFSET + steps * TRACER_SPACING;
        }
        Vector dir = delta.multiply(1.0 / len);
        int limit = Math.min(maxPoints, MAX_TRACER_POINTS);
        int emitted = 0;
        for (double d = firstTotal; d <= totalEnd && emitted < limit; d += TRACER_SPACING) {
            double along = d - distanceAlreadyFlown;
            if (along < 0.0 || along > len) {
                continue;
            }
            Location at = from.clone().add(dir.clone().multiply(along)).toLocation(world);
            emitter.particle(at, TRACER_PARTICLE, 1, 0.0);
            emitted++;
        }
        return emitted;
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

    private static Vector safeDirection(Vector direction) {
        if (direction == null || direction.lengthSquared() < 1e-6) {
            return new Vector(0, 0, 1);
        }
        return direction.clone().normalize();
    }

    private static Vector rightOf(Vector forward) {
        Vector right = forward.clone().crossProduct(WORLD_UP);
        if (right.lengthSquared() < 1e-6) {
            return new Vector(1, 0, 0);
        }
        return right.normalize();
    }
}
