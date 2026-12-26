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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

/**
 * The fire at a unit's muzzle, the empty cases its gun leaves in the air, and shields where they are hit. They are only looked at. Each is an item
 * display shown to the players near it who have the resource pack, and the game itself moves a case between the few
 * places it is given. {@link #tick()} runs every tick while {@link #busy()}.
 */
final class ShotDisplays {

    /** Ticks between two places a case is given. */
    static final int STEP = 4;
    /**
     * The custom model data strings the pack knows the flashes by: this and a number from 1 to {@link #FLASHES}. The top of
     * their models points where the gun does (build-support/gun-assets/flash.py).
     */
    static final String FLASH = "ironroost:projectile/flash_";
    static final int FLASHES = 6;
    /** Ticks a flash is seen. */
    static final int FLASH_TICKS = 2;
    /** Flashes at most at a time on the whole server, and how far away they are seen (blocks). */
    static final int MOST_FLASHES = 64;
    static final double FLASH_DISTANCE = 64;
    /** Ticks between the flames of one gun for players without the pack: a flame burns on for about a second. */
    static final int FLAME_PAUSE = 8;

    /**
     * The steps in which a shield that is hit fades: this and a number from 1 to {@link #BARRIERS}
     * (build-support/gun-assets/barrier.py). Players without the pack see a pane of the game's glass.
     */
    static final String BARRIER = "ironroost:projectile/barrier_";
    static final int BARRIERS = 3;
    /** The mark that stands for that pane. */
    static final String PANE = "pane";
    static final int BARRIER_STEP = 2;

    /** The steps in which the ring of a pulse fades: this and a number from 1 to {@link #WAVES} (build-support/gun-assets/wave.py). */
    static final String WAVE = "ironroost:projectile/wave_";
    static final int WAVES = 3;
    static final int WAVE_STEP = 4;
    /** Ticks it takes to spread, and how high the wall around it is made (blocks). */
    static final int WAVE_TICKS = 10;
    static final float WAVE_HEIGHT = 3;

    /** Shows an entity to one player. */
    interface Shower {
        void show(Player player, ItemDisplay display);
    }

    /** Shows the game's own flames to those without the pack. */
    interface Flames {
        void show(List<Player> players, Location at, double size);
    }

    /** The ring of a pulse for those without the pack, made of dots. */
    private record Ripple(Location middle, double radius, List<Player> viewers, int born) {
    }

    private abstract static class Piece {
        final ItemDisplay display;
        /** The unit whose case it is; null for a flash. */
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
    private final Flames flames;
    private final IntSupplier clock;
    private final RandomGenerator random;
    private final List<Piece> pieces = new ArrayList<>();
    /** Cases in the air of each unit. */
    private final Map<UUID, Integer> cases = new HashMap<>();
    private int flashes;
    private final List<Ripple> ripples = new ArrayList<>();
    private java.util.function.BiConsumer<List<Player>, Location> dots = (players, at) -> { };
    /** The tick each unit last had flames. */
    private final Map<UUID, Integer> flamed = new HashMap<>();
    /** The number of each unit's last flash. */
    private final Map<UUID, Integer> looks = new HashMap<>();
    private Visuals.ShotStyle style = Visuals.ShotStyle.DEFAULT;

    /** {@code items}: the item with a mark, which looks like nothing without the pack (but {@link #PANE}). {@code clock}: the server's tick. */
    ShotDisplays(Function<String, ItemStack> items, Predicate<Player> hasPack, Shower shower, Flames flames,
                 IntSupplier clock, RandomGenerator random) {
        this.items = items;
        this.hasPack = hasPack;
        this.shower = shower;
        this.flames = flames;
        this.clock = clock;
        this.random = random;
    }

    void style(Visuals.ShotStyle style) {
        this.style = style;
    }

    /** Throws out a case at a place, the way that location looks. */
    void casing(UUID unit, Casing kind, Location at) {
        int own = cases.getOrDefault(unit, 0);
        if (!style.casings() || own >= style.casingsPerUnit() || pieces.size() - flashes >= style.mostInAir()) {
            return;
        }
        Vector way = at.getDirection();
        Path path = new Path(kind, way, random);
        ItemDisplay d = spawn(ProjectileDisplay.turned(at, null), near(at, style.viewDistance(), true), kind.mark(), path.at(0), null);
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

    /**
     * Fire at a muzzle, {@code size} blocks long, the way that location looks. Never the same one twice in a row.
     * {@code pilot}, or null, doesn't see it.
     */
    void flash(UUID unit, Location at, double size, UUID pilot) {
        if (!style.flashes() || size <= 0 || at.getWorld() == null) {
            return;
        }
        int now = clock.getAsInt();
        Integer last = flamed.get(unit);
        if (last == null || now - last >= FLAME_PAUSE) {
            List<Player> plain = near(at, style.viewDistance(), false);
            plain.removeIf(p -> pilot != null && pilot.equals(p.getUniqueId()));
            if (!plain.isEmpty()) {
                if (flamed.size() >= 512) {
                    flamed.values().removeIf(tick -> now - tick >= FLAME_PAUSE);
                }
                flamed.put(unit, now);
                flames.show(plain, at, size);
            }
        }
        if (flashes >= MOST_FLASHES) {
            return;
        }
        List<Player> viewers = near(at, FLASH_DISTANCE, true);
        viewers.removeIf(p -> pilot != null && pilot.equals(p.getUniqueId()));
        ItemDisplay d = spawn(ProjectileDisplay.turned(at, at.getDirection()), viewers, look(unit),
                fire(size, new Vector3f(), new Quaternionf()), new Display.Brightness(15, 15));
        if (d == null) {
            return;
        }
        flashes++;
        pieces.add(new Piece(d, null, now) {
            @Override
            boolean step() {
                return age >= FLASH_TICKS;
            }
        });
    }

    /** A flash of this size: a little longer or wider each time. {@code turned}: from where the display looks to where the gun points. */
    private Transformation fire(double size, Vector3f moved, Quaternionf turned) {
        Vector3f scale = new Vector3f((float) (size * (0.8 + 0.4 * random.nextDouble())));
        scale.y = (float) (size * (0.8 + 0.4 * random.nextDouble()));
        return new Transformation(moved, turned.mul(ProjectileDisplay.TOP_AHEAD).rotateY((float) (random.nextDouble() * 2 * Math.PI)),
                scale, new Quaternionf());
    }

    /** How far in front of a pilot's eyes the fire of their drone is seen, and how far below the crosshair (blocks). */
    static final float VIEW_AHEAD = 0.4f, VIEW_DOWN = 0.12f;

    /**
     * The fire of a drone in the view of its pilot. {@code view} rides along with them, {@code eyes} blocks below their eyes, and
     * always faces them, so the fire stays in its place on their screen however they fly and turn. It is there until
     * {@link #endView}. False if they see none.
     */
    boolean flashInView(Player pilot, UUID unit, ItemDisplay view, Location seen, double size, double eyes) {
        if (!style.flashes() || size <= 0) {
            return false;
        }
        if (!hasPack.test(pilot)) {
            int now = clock.getAsInt();
            Integer last = flamed.get(pilot.getUniqueId());
            if (last == null || now - last >= FLAME_PAUSE) {
                flamed.put(pilot.getUniqueId(), now);
                flames.show(List.of(pilot), seen, size);
            }
            return false;
        }
        view.setItemStack(items.apply(look(unit)));
        view.setTransformation(fire(size, inView(seen.getPitch(), eyes), new Quaternionf().rotateY((float) Math.PI)));
        return true;
    }

    /** Where that is for a display that faces them: its x is to their right, y up on their screen, and z towards them. */
    static Vector3f inView(float pitch, double eyes) {
        return up(pitch, eyes).sub(0, VIEW_DOWN, VIEW_AHEAD);
    }

    /** The way from that display up to their eyes, as it is on their screen. */
    static Vector3f up(float pitch, double eyes) {
        double down = Math.toRadians(pitch);
        return new Vector3f(0, (float) (eyes * Math.cos(down)), (float) (eyes * Math.sin(down)));
    }

    static void endView(ItemDisplay view) {
        view.setItemStack(null);
    }

    /** A shield seen for a moment where it is hit, facing the way that location looks; {@code wearer} doesn't see it. */
    void barrier(Location at, double size, UUID wearer) {
        barrier(at, size, wearer, true);
        barrier(at, size, wearer, false);
    }

    private void barrier(Location at, double size, UUID wearer, boolean pack) {
        if (flashes >= MOST_FLASHES) {
            return;
        }
        List<Player> viewers = near(at, style.viewDistance() > 0 ? style.viewDistance() : 32, pack);
        viewers.removeIf(p -> wearer.equals(p.getUniqueId()));
        ItemDisplay d = viewers.isEmpty() ? null : spawn(ProjectileDisplay.turned(at, at.getDirection()), viewers,
                items.apply(pack ? BARRIER + 1 : PANE), sized(size * 0.75), new Display.Brightness(15, 15));
        if (d == null) {
            return;
        }
        flashes++;
        pieces.add(new Piece(d, null, clock.getAsInt()) {
            @Override
            boolean step() {
                if (age == 1) {
                    display.setInterpolationDelay(0);
                    display.setInterpolationDuration(BARRIER_STEP);
                    display.setTransformation(sized(size));
                }
                if (pack && age % BARRIER_STEP == 0 && age / BARRIER_STEP < BARRIERS) {
                    display.setItemStack(items.apply(BARRIER + (1 + age / BARRIER_STEP)));
                }
                return age >= BARRIERS * BARRIER_STEP;
            }
        });
    }

    /** How a dot of a pulse's ring is shown to those without the pack. */
    void dots(java.util.function.BiConsumer<List<Player>, Location> dots) {
        this.dots = dots;
    }

    /** The ring of a pulse, which reaches {@code radius} blocks in {@link #WAVE_TICKS}. */
    void wave(Location at, double radius) {
        if (at.getWorld() == null || radius <= 0) {
            return;
        }
        int now = clock.getAsInt();
        List<Player> plain = near(at, FLASH_DISTANCE, false);
        if (!plain.isEmpty()) {
            ripples.add(new Ripple(at.clone(), radius, plain, now));
        }
        ItemDisplay d = spawn(ProjectileDisplay.turned(at, null), near(at, FLASH_DISTANCE, true), WAVE + 1, flat(0.5),
                new Display.Brightness(15, 15));
        if (d == null) {
            return;
        }
        flashes++;
        pieces.add(new Piece(d, null, now) {
            @Override
            boolean step() {
                if (age == 1) {
                    display.setInterpolationDelay(0);
                    display.setInterpolationDuration(WAVE_TICKS);
                    display.setTransformation(flat(2 * radius));
                }
                if (age % WAVE_STEP == 0 && age / WAVE_STEP < WAVES) {
                    display.setItemStack(items.apply(WAVE + (1 + age / WAVE_STEP)));
                }
                return age >= WAVES * WAVE_STEP;
            }
        });
    }

    private static Transformation flat(double across) {
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f((float) across,
                (float) Math.min(across, WAVE_HEIGHT), (float) across), new Quaternionf());
    }

    /** One tick of a ring of dots. True when it is over. */
    private boolean spread(Ripple r, int now) {
        int age = now - r.born();
        double out = r.radius() * Math.min(age, WAVE_TICKS) / WAVE_TICKS;
        int count = (int) Math.clamp(Math.round(out * 5), 8, 64);
        for (int i = 0; i < count; i++) {
            double angle = 2 * Math.PI * i / count;
            dots.accept(r.viewers(), r.middle().clone().add(Math.cos(angle) * out, 0, Math.sin(angle) * out));
        }
        return age >= WAVE_TICKS;
    }

    private static Transformation sized(double size) {
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f((float) size), new Quaternionf());
    }

    /** The mark of a unit's next flash: any but its last. */
    private String look(UUID unit) {
        if (looks.size() >= 512) {
            looks.clear();
        }
        int look = looks.merge(unit, 1 + random.nextInt(FLASHES),
                (last, any) -> 1 + (last + random.nextInt(FLASHES - 1)) % FLASHES);
        return FLASH + look;
    }

    /** The players this near who have the pack, or who don't. */
    private List<Player> near(Location at, double distance, boolean pack) {
        List<Player> found = new ArrayList<>();
        if (at.getWorld() != null) {
            for (Player p : at.getWorld().getPlayers()) {
                Location eyes = p.getLocation();
                if (eyes != null && at.getWorld().equals(eyes.getWorld())
                        && eyes.distanceSquared(at) <= distance * distance && hasPack.test(p) == pack) {
                    found.add(p);
                }
            }
        }
        return found;
    }

    /** The entity, or null if there is nobody to see it. {@code glow}: null for the light of the place. */
    private ItemDisplay spawn(Location at, List<Player> viewers, String mark, Transformation pose, Display.Brightness glow) {
        return viewers.isEmpty() ? null : spawn(at, viewers, items.apply(mark), pose, glow);
    }

    private ItemDisplay spawn(Location at, List<Player> viewers, ItemStack item, Transformation pose, Display.Brightness glow) {
        ItemDisplay made = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setItemStack(item);
            d.setTransformation(pose);
            d.setBrightness(glow);
        });
        viewers.forEach(p -> shower.show(p, made));
        return made;
    }

    boolean busy() {
        return !pieces.isEmpty() || !ripples.isEmpty();
    }

    void tick() {
        int now = clock.getAsInt();
        ripples.removeIf(r -> now > r.born() && spread(r, now));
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
        ripples.clear();
    }

    private void over(Piece piece) {
        piece.display.remove();
        if (piece.unit == null) {
            flashes--;
            return;
        }
        cases.computeIfPresent(piece.unit, (id, n) -> n > 1 ? n - 1 : null);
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
