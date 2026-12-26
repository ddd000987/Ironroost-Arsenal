package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

/**
 * Healing beams as players with the resource pack see them: a soft beam, a ring at the feet of whoever it is on, and plus
 * signs that rise from them (build-support/gun-assets/heal.py). A beam and a ring are shown again on every tick and go
 * once they aren't any more. {@link #tick()} runs every tick while {@link #busy()}.
 */
final class HealDisplays {

    static final String BEAM = "ironroost:projectile/heal_beam", RING = "ironroost:projectile/heal_ring",
            PLUS = "ironroost:projectile/heal_plus";
    /** Beams, rings and signs at most at a time on the whole server; the others are seen as dots. */
    static final int MOST = 128;
    /** Ticks over which a game spreads each move: a beam follows closely, a ring as the game moves whoever stands in it. */
    private static final int BEAM_GLIDE = 1, RING_GLIDE = 3;
    /** How high over the ground a ring lies, and in how many ticks it gets a little wider or narrower, and by how much. */
    private static final double RING_UP = 0.03, BREATH = 0.012;
    private static final int BREATH_TICKS = 24;
    /** Ticks between two signs, how long each of the three parts of its way takes, how high it rises and how big it is (blocks). */
    static final int PLUS_EVERY = 16;
    private static final int[] PLUS_WAY = {10, 24, 14};
    private static final float PLUS_RISE = 1.45f, PLUS_SIZE = 0.34f;
    /** A beam in the view of a pilot: where it starts, how much of it is missing before the crosshair, and how thick it is. */
    private static final float VIEW_AHEAD = 0.75f, VIEW_DOWN = 0.34f, VIEW_SHORT = 0.4f, VIEW_LEAST = 0.6f, VIEW_THICK = 0.6f;

    /** {@code patient}: whom it is on; null for a beam fired by hand. */
    private record Key(UUID unit, UUID patient, boolean ring) {
    }

    private static final class Shown {
        final ItemDisplay display;
        final Set<UUID> viewers = new HashSet<>();
        final int born;
        int seen;
        Location at;
        double size;
        /** Rings: the next sign. */
        int nextPlus;

        Shown(ItemDisplay display, Location at, double size, int born) {
            this.display = display;
            this.at = at;
            this.size = size;
            this.born = born;
        }
    }

    private record Sign(ItemDisplay display, int born) {
    }

    private final Function<String, ItemStack> items;
    private final Predicate<Player> hasPack;
    private final ShotDisplays.Shower shower;
    private final IntSupplier clock;
    private final RandomGenerator random;
    private final Map<Key, Shown> shown = new HashMap<>();
    private final List<Sign> signs = new ArrayList<>();

    HealDisplays(Function<String, ItemStack> items, Predicate<Player> hasPack, ShotDisplays.Shower shower, IntSupplier clock,
                 RandomGenerator random) {
        this.items = items;
        this.hasPack = hasPack;
        this.shower = shower;
        this.clock = clock;
        this.random = random;
    }

    /** Shows a beam for this tick. Returns those of {@code viewers} who don't see it. */
    List<Player> beam(UUID unit, UUID patient, Location from, Location to, Collection<? extends Player> viewers) {
        Vector way = to.toVector().subtract(from.toVector());
        double length = way.length();
        if (length < 1e-6) {
            return List.of();
        }
        Location middle = from.clone().add(way.clone().multiply(0.5)).setDirection(way);
        return show(new Key(unit, patient, false), middle, length, viewers, BEAM, BEAM_GLIDE, s -> {
            if (Math.abs(s.size - length) > 0.01) {
                s.size = length;
                pose(s.display, stretched(length), BEAM_GLIDE);
            }
        }, stretched(length));
    }

    /** The same for the ring around {@code feet}; {@code heals}: signs rise there. */
    List<Player> ring(UUID unit, UUID patient, Location feet, double radius, boolean heals, Collection<? extends Player> viewers) {
        Location at = feet.clone().add(0, RING_UP, 0);
        at.setYaw(0);
        at.setPitch(0);
        int now = clock.getAsInt();
        return show(new Key(unit, patient, true), at, radius, viewers, RING, RING_GLIDE, s -> {
            int age = now - s.born;
            if (age > 0 && age % BREATH_TICKS == 1 || s.size != radius) {
                s.size = radius;
                pose(s.display, flat(radius * (1 + (age / BREATH_TICKS % 2 == 0 ? BREATH : -BREATH))), BREATH_TICKS);
            }
            if (heals && now >= s.nextPlus) {
                s.nextPlus = now + PLUS_EVERY;
                sign(feet, viewers);
            }
        }, flat(radius));
    }

    private List<Player> show(Key key, Location at, double size, Collection<? extends Player> viewers, String mark, int glide,
                              Consumer<Shown> change, Transformation pose) {
        List<Player> pack = new ArrayList<>(), rest = new ArrayList<>();
        for (Player p : viewers) {
            (hasPack.test(p) ? pack : rest).add(p);
        }
        Shown s = shown.get(key);
        if (s != null && (!s.display.isValid() || s.at.getWorld() != at.getWorld())) {
            s.display.remove();
            shown.remove(key);
            s = null;
        }
        if (pack.isEmpty()) {
            return rest; // one that is still there goes on the next tick
        }
        if (s == null) {
            if (shown.size() + signs.size() >= MOST) {
                return List.copyOf(viewers);
            }
            s = new Shown(spawn(at, mark, d -> {
                d.setTeleportDuration(glide);
                d.setTransformation(pose);
            }), at.clone(), size, clock.getAsInt());
            shown.put(key, s);
        }
        s.seen = clock.getAsInt();
        for (Player p : pack) {
            if (s.viewers.add(p.getUniqueId())) {
                shower.show(p, s.display);
            }
        }
        if (s.at.distanceSquared(at) > 1e-6 || s.at.getYaw() != at.getYaw() || s.at.getPitch() != at.getPitch()) {
            s.at = at.clone();
            s.display.teleport(at);
        }
        change.accept(s);
        return rest;
    }

    private ItemDisplay spawn(Location at, String mark, Consumer<ItemDisplay> more) {
        ItemStack item = items.apply(mark);
        return at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setItemStack(item);
            d.setBrightness(new Display.Brightness(15, 15));
            more.accept(d);
        });
    }

    private static void pose(ItemDisplay d, Transformation pose, int ticks) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(pose);
    }

    private static Transformation stretched(double length) {
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1, 1, (float) length), new Quaternionf());
    }

    private static Transformation flat(double radius) {
        float across = (float) (2 * radius);
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(across, 1, across), new Quaternionf());
    }

    // ------------------------------------------------------------------ the signs

    private void sign(Location feet, Collection<? extends Player> viewers) {
        if (shown.size() + signs.size() >= MOST) {
            return;
        }
        double angle = random.nextDouble() * 2 * Math.PI, off = 0.5 + 0.2 * random.nextDouble();
        Location at = feet.clone().add(Math.cos(angle) * off, 0.35 + 0.35 * random.nextDouble(), Math.sin(angle) * off);
        at.setYaw(0);
        at.setPitch(0);
        ItemDisplay d = spawn(at, PLUS, made -> {
            made.setBillboard(Display.Billboard.VERTICAL); // it turns to each viewer, and its way up stays up
            made.setTransformation(risen(0, 0));
        });
        viewers.stream().filter(hasPack).forEach(p -> shower.show(p, d));
        signs.add(new Sign(d, clock.getAsInt()));
    }

    /** {@code part}: how much of its way up is done; {@code size}: how much of its size it has. */
    private static Transformation risen(float part, float size) {
        return new Transformation(new Vector3f(0, PLUS_RISE * part, 0), new Quaternionf(), new Vector3f(PLUS_SIZE * size), new Quaternionf());
    }

    /** One tick of a sign: it grows, rises and shrinks, each told to the game once. True when it is over. */
    private static boolean rise(Sign s, int age) {
        int whole = 0, all = PLUS_WAY[0] + PLUS_WAY[1] + PLUS_WAY[2];
        for (int part = 0; part < PLUS_WAY.length; part++) {
            if (age == whole + 1) {
                pose(s.display, risen((float) (whole + PLUS_WAY[part]) / all, part < 2 ? 1 : 0), PLUS_WAY[part]);
            }
            whole += PLUS_WAY[part];
        }
        return age > all || !s.display.isValid();
    }

    // ------------------------------------------------------------------ what a pilot sees of their own beam

    /**
     * The beam in the view of the pilot who points it, from below up to {@code far} blocks along their crosshair. Like the
     * fire of their guns ({@link ShotDisplays#flashInView}) it keeps its place on their screen. {@code first}: it wasn't on.
     */
    void inView(ItemDisplay view, float pitch, double far, double eyes, boolean first) {
        if (first) {
            view.setItemStack(items.apply(BEAM));
        }
        Transformation pose = viewed(pitch, far, eyes);
        if (first || !pose.equals(view.getTransformation())) {
            pose(view, pose, first ? 0 : 1);
        }
    }

    static Transformation viewed(float pitch, double far, double eyes) {
        Vector3f from = new Vector3f(0, -VIEW_DOWN, -VIEW_AHEAD);
        Vector3f to = new Vector3f(0, 0, (float) -Math.max(far, VIEW_AHEAD + VIEW_LEAST));
        Vector3f way = new Vector3f(to).sub(from);
        float length = way.length(), left = Math.max(VIEW_LEAST / 2, length - VIEW_SHORT);
        way.div(length);
        Vector3f middle = new Vector3f(way).mul(left / 2).add(from).add(ShotDisplays.up(pitch, eyes));
        return new Transformation(middle, new Quaternionf().rotationX((float) Math.atan2(-way.y, way.z)),
                new Vector3f(VIEW_THICK, VIEW_THICK, left), new Quaternionf());
    }

    // ------------------------------------------------------------------

    boolean busy() {
        return !shown.isEmpty() || !signs.isEmpty();
    }

    void tick() {
        int now = clock.getAsInt();
        shown.values().removeIf(s -> {
            boolean over = now - s.seen > 1 || !s.display.isValid();
            if (over) {
                s.display.remove();
            }
            return over;
        });
        signs.removeIf(s -> {
            boolean over = rise(s, now - s.born);
            if (over) {
                s.display.remove();
            }
            return over;
        });
    }

    void clear() {
        shown.values().forEach(s -> s.display.remove());
        shown.clear();
        signs.forEach(s -> s.display.remove());
        signs.clear();
    }
}
