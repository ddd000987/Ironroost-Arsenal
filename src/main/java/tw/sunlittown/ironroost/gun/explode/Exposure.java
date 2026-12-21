package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How much of an explosion reaches each entity it covers, from 0 to 1 (plan 5.3: someone behind a wall takes less).
 * The damage and the knockback are multiplied by it. Rewritten from WeaponMechanics' {@code DefaultExposure},
 * {@code OptimizedExposure}, {@code DistanceExposure} and {@code VoidExposure} (MIT, see NOTICE) with their numbers;
 * no file was copied whole.
 */
public enum Exposure {

    /**
     * Distance and cover: {@code (2r - d) / 2r} (r = the shape's reach, d = the distance to the entity's feet), times the
     * share of rays from the centre to a grid of points over the entity's box that no block stops (as the game does for
     * its own explosions). Behind a solid wall: 0.
     */
    DEFAULT,
    /** As {@link #DEFAULT}, with 8 rays to the box's corners and one to its middle that counts as 4 (cheaper). */
    OPTIMIZED,
    /** Only distance: {@code (r - d) / r}; walls don't help. */
    DISTANCE,
    /** Everyone in the shape takes it whole ({@code VOID} in WeaponMechanics). */
    NONE;

    /** The gun file name, or null for an unknown one. */
    public static Exposure parse(String s) {
        String t = s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
        if (t.equals("VOID")) {
            return NONE;
        }
        for (Exposure e : values()) {
            if (e.name().equals(t)) {
                return e;
            }
        }
        return null;
    }

    /** Every entity of {@code entities} with its exposure; entities with none are left out. */
    public Map<LivingEntity, Double> map(World world, Vector o, ExplosionShape shape, List<LivingEntity> entities,
                                         ExplosionWorld in) {
        Map<LivingEntity, Double> out = new LinkedHashMap<>();
        double reach = shape.maxDistance();
        for (LivingEntity e : entities) {
            Vector feet = e.getLocation().toVector();
            double d = feet.distance(o);
            double value = switch (this) {
                case NONE -> 1.0;
                case DISTANCE -> reach <= 0 ? 0 : (reach - d) / reach;
                case DEFAULT, OPTIMIZED -> {
                    double wide = reach * 2;
                    double rate = wide <= 0 ? 0 : (wide - d) / wide;
                    if (rate > 1.0 || d == 0) {
                        // WeaponMechanics skips these (an entity exactly at the centre is left out there too); the
                        // centre itself counts as fully exposed here so a grenade at someone's feet still hurts them
                        yield d == 0 ? 1.0 : 0;
                    }
                    BoundingBox box = in.box(e);
                    double cover = this == DEFAULT ? grid(world, o, box, in) : corners(world, o, box, in);
                    yield rate * cover;
                }
            };
            if (value > 0) {
                out.put(e, Math.min(1.0, value));
            }
        }
        return out;
    }

    /** WeaponMechanics' {@code DefaultExposure#getExposure}: rays to a grid over the box, the share that got through. */
    static double grid(World world, Vector o, BoundingBox box, ExplosionWorld in) {
        if (box == null) {
            return 0;
        }
        double stepX = box.getWidthX() * 2 + 1, stepY = box.getHeight() * 2 + 1, stepZ = box.getWidthZ() * 2 + 1;
        double gx = 1 / stepX, gy = 1 / stepY, gz = 1 / stepZ;
        double d3 = (1 - Math.floor(stepX) * gx) / 2, d4 = (1 - Math.floor(stepZ) * gz) / 2;
        int ok = 0, all = 0;
        for (double x = 0; x <= 1; x += gx) {
            for (double y = 0; y <= 1; y += gy) {
                for (double z = 0; z <= 1; z += gz) {
                    Vector p = new Vector(lerp(box.getMinX(), box.getMaxX(), x) + d3, lerp(box.getMinY(), box.getMaxY(), y),
                            lerp(box.getMinZ(), box.getMaxZ(), z) + d4);
                    if (!in.blocked(world, o, p)) {
                        ok++;
                    }
                    all++;
                }
            }
        }
        return all == 0 ? 0 : (double) ok / all;
    }

    /** WeaponMechanics' {@code OptimizedExposure#getExposure}: the 8 corners, and the middle counting as 4. */
    static double corners(World world, Vector o, BoundingBox box, ExplosionWorld in) {
        if (box == null) {
            return 0;
        }
        int ok = 0, all = 0;
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) {
                for (int z = 0; z <= 1; z++) {
                    Vector p = new Vector(lerp(box.getMinX(), box.getMaxX(), x), lerp(box.getMinY(), box.getMaxY(), y),
                            lerp(box.getMinZ(), box.getMaxZ(), z));
                    if (!in.blocked(world, o, p)) {
                        ok++;
                    }
                    all++;
                }
            }
        }
        if (!in.blocked(world, o, box.getCenter())) {
            ok += 4;
            all += 4;
        }
        return (double) ok / all;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
