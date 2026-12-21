package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * The area an explosion covers (plan 5.3): which blocks it may break and which living entities it reaches. Rewritten
 * from WeaponMechanics' {@code SphereExplosion}, {@code CubeExplosion}, {@code ParabolaExplosion} and
 * {@code DefaultExplosion} (MIT, see NOTICE) with their numbers, the edge noise included (a block near the edge is
 * left out by chance, so craters don't look cut by a ruler); no file was copied whole.
 */
public sealed interface ExplosionShape {

    /** The names a gun file uses ({@code explosion.shape}). */
    List<String> NAMES = List.of("sphere", "cube", "parabola", "default");

    /** The blocks inside (air included, the block damage filters them), for an explosion centred on {@code o}. */
    List<BlockSpot> blocks(World world, Vector o, ExplosionWorld in, RandomGenerator random);

    /** True if a point is inside the shape centred on {@code o}. */
    boolean contains(Vector o, Vector point);

    /** How far from the centre an entity can be and still be reached (the exposures scale with it). */
    double maxDistance();

    /** The living entities the explosion reaches: inside the shape by their feet. */
    default List<LivingEntity> entities(World world, Vector o, ExplosionWorld in) {
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : in.nearby(world, o, maxDistance() + 1)) {
            if (!e.isDead() && contains(o, e.getLocation().toVector())) {
                out.add(e);
            }
        }
        return out;
    }

    /** {@code Explosion_Shape: SPHERE}: a ball of {@code radius} blocks. */
    record Sphere(double radius) implements ExplosionShape {
        static final double NOISE_DISTANCE_SQUARED = 1.0, NOISE_CHANCE = 0.10;

        public List<BlockSpot> blocks(World world, Vector o, ExplosionWorld in, RandomGenerator random) {
            List<BlockSpot> out = new ArrayList<>();
            double r2 = radius * radius;
            int x1 = floor(o.getX() - radius), x2 = floor(o.getX() + radius);
            int y1 = floor(o.getY() - radius), y2 = floor(o.getY() + radius);
            int z1 = floor(o.getZ() - radius), z2 = floor(o.getZ() + radius);
            for (int x = x1; x < x2; x++) {
                for (int y = y1; y < y2; y++) {
                    for (int z = z1; z < z2; z++) {
                        BlockSpot b = new BlockSpot(x, y, z);
                        double d = b.distanceSquared(o.getX(), o.getY(), o.getZ());
                        if (d <= r2) {
                            if (r2 - d < NOISE_DISTANCE_SQUARED && random.nextDouble() < NOISE_CHANCE) {
                                continue;
                            }
                            out.add(b);
                        }
                    }
                }
            }
            return out;
        }

        public boolean contains(Vector o, Vector p) {
            return o.distanceSquared(p) < radius * radius;
        }

        public double maxDistance() {
            return radius;
        }
    }

    /** {@code Explosion_Shape: CUBE}: a box {@code width} blocks wide and deep and {@code height} blocks high. */
    record Cube(double width, double height) implements ExplosionShape {
        static final double NOISE_DISTANCE = 1.25, NOISE_CHANCE = 0.25;

        public List<BlockSpot> blocks(World world, Vector o, ExplosionWorld in, RandomGenerator random) {
            double w = width / 2, h = height / 2;
            List<BlockSpot> out = new ArrayList<>();
            int bx = o.getBlockX(), by = o.getBlockY(), bz = o.getBlockZ();
            for (int x = (int) -w; x < w; x++) {
                for (int y = (int) -h; y < h; y++) {
                    for (int z = (int) -w; z < w; z++) {
                        boolean edge = w - Math.abs(x) < NOISE_DISTANCE || h - Math.abs(y) < NOISE_DISTANCE
                                || w - Math.abs(z) < NOISE_DISTANCE;
                        if (edge && random.nextDouble() < NOISE_CHANCE) {
                            continue;
                        }
                        out.add(new BlockSpot(bx + x, by + y, bz + z));
                    }
                }
            }
            return out;
        }

        public boolean contains(Vector o, Vector p) {
            double w = width / 2, h = height / 2;
            return Math.abs(p.getX() - o.getX()) < w && Math.abs(p.getY() - o.getY()) < h
                    && Math.abs(p.getZ() - o.getZ()) < w;
        }

        public double maxDistance() {
            double w = width / 2, h = height / 2;
            return Math.sqrt(w * w + h * h);
        }
    }

    /**
     * {@code Explosion_Shape: PARABOLA}: a bowl, {@code depth} blocks deep, whose sides follow
     * {@code y = angle * x² - depth} (an angle under 1 makes it wider). Good for grenades lying on the ground.
     */
    record Parabola(double depth, double angle) implements ExplosionShape {
        static final double NOISE_DISTANCE = 1.25, NOISE_CHANCE = 0.25;

        public Parabola {
            depth = Math.abs(depth);
        }

        public List<BlockSpot> blocks(World world, Vector o, ExplosionWorld in, RandomGenerator random) {
            double d = -depth;
            double intercept = Math.sqrt(depth / angle);
            List<BlockSpot> out = new ArrayList<>();
            for (double x = -intercept; x < intercept; x++) {
                for (double y = d; y < -d; y++) {
                    for (double z = -intercept; z < intercept; z++) {
                        if (!test(x, y, z, 0)) {
                            continue;
                        }
                        if (random.nextDouble() < NOISE_CHANCE && !test(x, y, z, NOISE_DISTANCE)) {
                            continue; // near the edge
                        }
                        out.add(new BlockSpot(floor(o.getX() + x), floor(o.getY() + y), floor(o.getZ() + z)));
                    }
                }
            }
            return out;
        }

        /** Inside with {@code margin} blocks to spare on every side (0 = inside at all). */
        boolean test(double x, double y, double z, double margin) {
            double d = -depth;
            return angle * x * x + d - y <= -margin && -angle * x * x - d - y >= margin
                    && angle * z * z + d - y <= -margin && -angle * z * z - d - y >= margin;
        }

        public boolean contains(Vector o, Vector p) {
            return test(p.getX() - o.getX(), p.getY() - o.getY(), p.getZ() - o.getZ(), 0);
        }

        public double maxDistance() {
            return Math.max(Math.sqrt(depth / angle), depth);
        }
    }

    /**
     * {@code Explosion_Shape: DEFAULT}: the game's own explosion pattern. Rays leave the centre towards every point of a
     * {@code rays}×{@code rays}×{@code rays} grid's surface with a strength of {@code yield} × 0.7 to 1.3; every block a
     * ray passes takes away (its blast resistance + 0.3) × 0.3, every step of 0.3 blocks takes 0.225, and the blocks
     * passed while it is still strong are in the explosion. Entities within {@code yield} × 2 (+ 1) are reached.
     */
    record Vanilla(double yield, int rays) implements ExplosionShape {
        static final double STEP = 0.3, ABSORB = 0.3;

        public List<BlockSpot> blocks(World world, Vector o, ExplosionWorld in, RandomGenerator random) {
            if (yield < 0.1) {
                return List.of();
            }
            int bound = rays - 1;
            Set<BlockSpot> set = new LinkedHashSet<>();
            // rays cross the same blocks again and again (and each ray steps about three times through every block it
            // passes): each block is read from the world once (R5)
            java.util.Map<BlockSpot, BlockInfo> read = new java.util.HashMap<>();
            for (int k = 0; k < rays; k++) {
                for (int i = 0; i < rays; i++) {
                    for (int j = 0; j < rays; j++) {
                        if (!(k == 0 || k == bound || i == 0 || i == bound || j == 0 || j == bound)) {
                            continue;
                        }
                        Vector v = new Vector((double) k / bound * 2 - 1, (double) i / bound * 2 - 1,
                                (double) j / bound * 2 - 1).normalize();
                        double x = o.getX(), y = o.getY(), z = o.getZ();
                        float intensity = (float) (yield * (0.7F + random.nextFloat() * 0.6F));
                        while (intensity > 0) {
                            BlockSpot b = new BlockSpot(floor(x), floor(y), floor(z));
                            BlockInfo info = read.computeIfAbsent(b, s -> in.block(world, s.x(), s.y(), s.z()));
                            if (!info.empty()) {
                                intensity -= (float) ((info.resistance() + 0.3F) * ABSORB);
                            }
                            if (intensity > 0) {
                                set.add(b);
                            }
                            x += v.getX() * STEP;
                            y += v.getY() * STEP;
                            z += v.getZ() * STEP;
                            intensity -= (float) (STEP * 0.75);
                        }
                    }
                }
            }
            return new ArrayList<>(set);
        }

        public boolean contains(Vector o, Vector p) {
            return o.distanceSquared(p) < yield * yield;
        }

        public double maxDistance() {
            return yield * 2;
        }

        @Override
        public List<LivingEntity> entities(World world, Vector o, ExplosionWorld in) {
            List<LivingEntity> out = new ArrayList<>();
            Set<java.util.UUID> seen = new HashSet<>();
            for (LivingEntity e : in.nearby(world, o, yield * 2 + 1)) {
                if (!e.isDead() && seen.add(e.getUniqueId())) {
                    out.add(e);
                }
            }
            return out;
        }
    }

    static int floor(double d) {
        return (int) Math.floor(d);
    }

    /** The shape name with its numbers, for messages. */
    static String describe(ExplosionShape s) {
        String d = switch (s) {
            case Sphere sp -> "sphere r=" + sp.radius();
            case Cube c -> "cube " + c.width() + "x" + c.height();
            case Parabola p -> "parabola depth=" + p.depth() + " angle=" + p.angle();
            case Vanilla v -> "default yield=" + v.yield();
        };
        return d.toLowerCase(Locale.ROOT);
    }
}
