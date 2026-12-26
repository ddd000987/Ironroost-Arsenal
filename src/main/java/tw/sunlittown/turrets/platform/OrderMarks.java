package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

/**
 * What floats over the target or the place a player gave their drone, as they alone see it with the resource pack: an arrow
 * that looks at them, or a block that turns (build-support/gun-assets/mark.py). The server doesn't know the style of their
 * pack, so both are there and each style has a model for one of them. A mark is shown again on every tick and goes once it
 * isn't any more. {@link #tick()} runs every tick while {@link #busy()}.
 */
final class OrderMarks {

    static final String MARK = "ironroost:projectile/mark_", BLOCK = MARK + "block";
    /** How large the arrow and the block are (blocks), and from how far away on they grow so as to look no smaller. */
    private static final float ARROW = 0.72f, CUBE = 0.42f;
    private static final double GROWS_FROM = 8.5, MOST_GROWN = 16;
    /** How much of the arrow's height is between its middle and its tip. */
    private static final float TIP = 0.41f;
    /** It bobs this far up and down, a quarter of the way in each of these steps, in which the block turns by 45 degrees. */
    private static final float BOB = 0.05f;
    static final int STEP = 10;
    /** Ticks over which a game spreads each move, and how far one may be: further away it is another mark (blocks). */
    private static final int GLIDE = 3;
    private static final double JUMP = 4;
    /** How far away they are seen, in the game's own unit of 64 blocks. */
    private static final float SEEN = 4;

    private static final class Shown {
        final ItemDisplay arrow, block;
        final OrderMark kind;
        final int born;
        Location at;
        int seen;

        Shown(ItemDisplay arrow, ItemDisplay block, OrderMark kind, Location at, int born) {
            this.arrow = arrow;
            this.block = block;
            this.kind = kind;
            this.at = at;
            this.born = born;
        }

        boolean valid() {
            return arrow.isValid() && block.isValid();
        }

        void remove() {
            arrow.remove();
            block.remove();
        }
    }

    private final Function<String, ItemStack> items;
    private final Predicate<Player> hasPack;
    private final ShotDisplays.Shower shower;
    private final IntSupplier clock;
    private record Key(UUID viewer, boolean gun) {
    }

    /** By who sees it: a player has one drone out, which has one order, and one gun in hand. */
    private final Map<Key, Shown> shown = new HashMap<>();

    OrderMarks(Function<String, ItemStack> items, Predicate<Player> hasPack, ShotDisplays.Shower shower, IntSupplier clock) {
        this.items = items;
        this.hasPack = hasPack;
        this.shower = shower;
        this.clock = clock;
    }

    /** Shows the mark for this tick, its tip at {@code tip}. False if this player doesn't see it. */
    boolean show(Player viewer, Location tip, OrderMark kind) {
        if (!hasPack.test(viewer) || !tip.getWorld().isChunkLoaded(tip.getBlockX() >> 4, tip.getBlockZ() >> 4)) {
            return false;
        }
        Location at = tip.clone();
        at.setYaw(0);
        at.setPitch(0);
        int now = clock.getAsInt();
        Location eyes = viewer.getEyeLocation();
        double far = eyes.getWorld() == at.getWorld() ? eyes.distance(at) : 0;
        float size = (float) Math.clamp(far / GROWS_FROM, 1, MOST_GROWN);
        Key key = new Key(viewer.getUniqueId(), kind == OrderMark.LOCK);
        Shown s = shown.get(key);
        if (s != null && (!s.valid() || s.kind != kind || s.at.getWorld() != at.getWorld()
                || s.at.distanceSquared(at) > JUMP * JUMP)) {
            s.remove();
            s = null;
        }
        if (s == null) {
            s = new Shown(spawn(viewer, at, MARK + kind.arrow(), Display.Billboard.VERTICAL, arrow(0, size)),
                    spawn(viewer, at, BLOCK, Display.Billboard.FIXED, block(0, size)), kind, at, now);
            shown.put(key, s);
        } else if (s.at.distanceSquared(at) > 1e-6) {
            s.at = at;
            s.arrow.teleport(at);
            s.block.teleport(at);
        }
        s.seen = now;
        int age = now - s.born;
        if (age % STEP == 1) { // the game may not have it yet on the tick it is made
            pose(s.arrow, arrow(age / STEP + 1, size));
            pose(s.block, block(age / STEP + 1, size));
        }
        return true;
    }

    private ItemDisplay spawn(Player viewer, Location at, String mark, Display.Billboard turns, Transformation pose) {
        ItemStack item = items.apply(mark);
        ItemDisplay made = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setItemStack(item);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(SEEN);
            d.setTeleportDuration(GLIDE);
            d.setBillboard(turns);
            d.setTransformation(pose);
        });
        shower.show(viewer, made);
        return made;
    }

    private static void pose(ItemDisplay d, Transformation pose) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(STEP);
        d.setTransformation(pose);
    }

    static Transformation arrow(int step, float size) {
        return new Transformation(new Vector3f(0, (ARROW * TIP + bob(step)) * size, 0), new Quaternionf(),
                new Vector3f(ARROW * size), new Quaternionf());
    }

    static Transformation block(int step, float size) {
        return new Transformation(new Vector3f(0, (CUBE / 2 + bob(step)) * size, 0),
                new Quaternionf().rotationY((float) (Math.PI / 4 * (step % 8))), new Vector3f(CUBE * size), new Quaternionf());
    }

    private static float bob(int step) {
        return BOB * switch (step % 4) {
            case 1 -> 2;
            case 3 -> 0;
            default -> 1;
        };
    }

    boolean busy() {
        return !shown.isEmpty();
    }

    void tick() {
        int now = clock.getAsInt();
        shown.values().removeIf(s -> {
            boolean over = now - s.seen > 1 || !s.valid();
            if (over) {
                s.remove();
            }
            return over;
        });
    }

    void clear() {
        shown.values().forEach(Shown::remove);
        shown.clear();
    }
}
