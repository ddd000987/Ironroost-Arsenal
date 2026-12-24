package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

/**
 * The small things a unit's gun leaves in the air: empty cases, and the bullets of guns that hit at once. They are only
 * looked at. Each is an item display shown to the players near it who have the resource pack, and the game itself moves
 * it between the few places it is given. {@link #tick()} runs every tick while {@link #busy()}.
 */
final class ShotDisplays {

    /** The mark of the bullet of a gun that hits at once. */
    static final String BULLET = "ironroost:projectile/bullet";
    static final float BULLET_SCALE = 0.5f;
    /** Blocks a bullet is seen to fly in a tick. */
    static final double BULLET_SPEED = 3.5;
    /** Closer targets than this get no bullet: it would be gone before it is seen. */
    static final double BULLET_MIN = 2;
    /** Ticks between two places a case is given. */
    static final int STEP = 4;
    /** Units whose shots are counted at once; the one that fired longest ago is forgotten first. */
    private static final int COUNTED = 512;

    /** Shows an entity to one player. */
    interface Shower {
        void show(Player player, ItemDisplay display);
    }

    private abstract static class Piece {
        final ItemDisplay display;
        final UUID unit;
        private final int born;
        int age;

        Piece(ItemDisplay display, UUID unit, int born) {
            this.display = display;
            this.unit = unit;
            this.born = born;
        }

        /** One tick, from the one after it appeared. True when it is over. */
        abstract boolean step();
    }

    private final Function<String, ItemStack> items;
    private final Predicate<Player> hasPack;
    private final Shower shower;
    private final IntSupplier clock;
    private final RandomGenerator random;
    private final List<Piece> pieces = new ArrayList<>();
    /** Cases in the air of each unit. */
    private final Map<UUID, Integer> cases = new HashMap<>();
    /** Shots of each unit since its last bullet that was seen. */
    private final Map<UUID, Integer> shots = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Integer> eldest) {
            return size() > COUNTED;
        }
    };
    private Visuals.ShotStyle style = Visuals.ShotStyle.DEFAULT;

    /** {@code items}: the item with a mark, which looks like nothing without the pack. {@code clock}: the server's tick. */
    ShotDisplays(Function<String, ItemStack> items, Predicate<Player> hasPack, Shower shower, IntSupplier clock,
                 RandomGenerator random) {
        this.items = items;
        this.hasPack = hasPack;
        this.shower = shower;
        this.clock = clock;
        this.random = random;
    }

    void style(Visuals.ShotStyle style) {
        this.style = style;
    }

    /** Throws out a case at a place, the way that location looks. */
    void casing(UUID unit, Casing kind, Location at) {
        int own = cases.getOrDefault(unit, 0);
        if (!style.casings() || own >= style.casingsPerUnit() || pieces.size() >= style.mostInAir()) {
            return;
        }
        Vector way = at.getDirection();
        Path path = new Path(kind, way, random);
        ItemDisplay d = spawn(ProjectileDisplay.turned(at, null), kind.mark(), path.at(0));
        if (d == null) {
            return;
        }
        cases.put(unit, own + 1);
        pieces.add(new Piece(d, unit, clock.getAsInt()) {
            @Override
            boolean step() {
                if (age > kind.life()) {
                    return true;
                }
                if (age % STEP == 1) {
                    display.setInterpolationDelay(0);
                    display.setInterpolationDuration(STEP);
                    display.setTransformation(path.at(age - 1 + STEP));
                }
                return false;
            }
        });
    }

    /** A shot of a gun that hits at once: every few of them a bullet is seen on its way. */
    void bullet(UUID unit, Location from, Location to) {
        if (style.bulletEvery() <= 0 || from.getWorld() == null || !from.getWorld().equals(to.getWorld())) {
            return;
        }
        int shot = shots.merge(unit, 1, Integer::sum);
        if (shot < style.bulletEvery()) {
            return;
        }
        shots.put(unit, 0);
        Vector way = to.toVector().subtract(from.toVector());
        double distance = way.length();
        if (distance < BULLET_MIN || pieces.size() >= style.mostInAir()) {
            return;
        }
        int ticks = (int) Math.max(1, Math.min(40, Math.round(distance / BULLET_SPEED)));
        ItemDisplay d = spawn(ProjectileDisplay.turned(from, way), BULLET, new Transformation(new Vector3f(),
                new Quaternionf(ProjectileDisplay.TOP_AHEAD), new Vector3f(BULLET_SCALE), new Quaternionf()));
        if (d == null) {
            return;
        }
        Location end = ProjectileDisplay.turned(to, way);
        pieces.add(new Piece(d, null, clock.getAsInt()) {
            @Override
            boolean step() {
                if (age == 1) {
                    display.setTeleportDuration(ticks);
                    display.teleport(end);
                }
                return age > ticks;
            }
        });
    }

    /** The entity, or null if nobody near would see it. */
    private ItemDisplay spawn(Location at, String mark, Transformation pose) {
        if (at.getWorld() == null) {
            return null;
        }
        double far = style.viewDistance() * style.viewDistance();
        List<Player> viewers = new ArrayList<>();
        for (Player p : at.getWorld().getPlayers()) {
            Location eyes = p.getLocation();
            if (eyes != null && at.getWorld().equals(eyes.getWorld()) && eyes.distanceSquared(at) <= far && hasPack.test(p)) {
                viewers.add(p);
            }
        }
        if (viewers.isEmpty()) {
            return null;
        }
        ItemStack item = items.apply(mark);
        ItemDisplay made = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setItemStack(item);
            d.setTransformation(pose);
        });
        viewers.forEach(p -> shower.show(p, made));
        return made;
    }

    boolean busy() {
        return !pieces.isEmpty();
    }

    void tick() {
        int now = clock.getAsInt();
        pieces.removeIf(piece -> {
            if (piece.born == now) {
                return false; // the game must see where it starts before it is told where it goes
            }
            piece.age++;
            boolean over = !piece.display.isValid() || piece.step();
            if (over) {
                over(piece);
            }
            return over;
        });
    }

    /** Takes all of them away. */
    void clear() {
        pieces.forEach(this::over);
        pieces.clear();
        shots.clear();
    }

    private void over(Piece piece) {
        piece.display.remove();
        if (piece.unit != null) {
            cases.computeIfPresent(piece.unit, (id, n) -> n > 1 ? n - 1 : null);
        }
    }

    /** The way of one case: thrown out and up, falling, turning evenly. */
    static final class Path {
        private final Casing kind;
        private final Vector3f speed;
        private final Quaternionf start;
        private final Vector3f axis;

        /** {@code way}: where the gun throws it (its height doesn't matter). */
        Path(Casing kind, Vector way, RandomGenerator random) {
            this.kind = kind;
            Vector3f out = new Vector3f((float) way.getX(), 0, (float) way.getZ());
            if (out.lengthSquared() < 1e-6f) {
                out.set(1, 0, 0);
            }
            out.normalize();
            Vector3f up = new Vector3f(0, 1, 0);
            Vector3f across = up.cross(out, new Vector3f());
            this.speed = new Vector3f(out).mul((float) (kind.out() * (0.75 + 0.5 * random.nextDouble())))
                    .add(new Vector3f(across).mul((float) (0.05 * (random.nextDouble() - 0.5))))
                    .add(0, (float) (kind.up() * (0.85 + 0.3 * random.nextDouble())), 0);
            // the model stands upright, its mouth on top: a case thrown to the side still lies along the barrel, and the
            // heavy one leaves the back of its gun bottom first
            boolean backwards = kind == Casing.HEAVY;
            this.start = new Quaternionf().rotationTo(up, backwards ? new Vector3f(out).negate() : across);
            this.axis = new Vector3f(backwards ? across : up).add((float) (random.nextDouble() - 0.5) * 0.8f,
                    (float) (random.nextDouble() - 0.5) * 0.4f, (float) (random.nextDouble() - 0.5) * 0.8f).normalize();
        }

        /** Its pose this many ticks after the shot. */
        Transformation at(int tick) {
            Vector3f moved = new Vector3f(speed).mul(tick).sub(0, (float) (Casing.GRAVITY * tick * tick / 2), 0);
            Quaternionf turned = new Quaternionf().rotationAxis((float) Math.toRadians(kind.spin() * tick), axis).mul(start);
            return new Transformation(moved, turned, new Vector3f(kind.scale()), new Quaternionf());
        }
    }
}
