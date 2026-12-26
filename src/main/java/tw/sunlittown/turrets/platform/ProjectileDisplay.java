package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.function.Consumer;

/** The item display that shows a projectile in the air. It is never saved with the world. */
public final class ProjectileDisplay {

    /** Turns a model's top (up) to where the entity looks. */
    static final Quaternionf TOP_AHEAD = new Quaternionf().rotateX((float) Math.PI / 2);

    /** How high a dropped item's middle is shown (the model's {@code ground} translation, 2 pixels). */
    private static final float GROUND_MIDDLE = 2 / 16f;
    /** How far off the ground a landed explosive is stopped, about. */
    private static final float OFF_GROUND = 0.02f;

    /** How far away what flies is seen, in steps of 64 blocks (less for players who set their entity distance lower). */
    private static final float SEEN = 4;

    /** Where the flame of a motor starts behind the model's middle, and its size (the fire stands 1.4 blocks high). */
    private static final float TAIL = 0.38f;
    private static final float FLAME_WIDTH = 0.55f;
    private static final float FLAME_LENGTH = 0.8f;

    private final ItemDisplay entity;
    private final boolean pointed;
    private float radius;
    /** The flame of its motor, or null. */
    private BlockDisplay flame;

    private ProjectileDisplay(ItemDisplay entity, boolean pointed) {
        this.entity = entity;
        this.pointed = pointed;
    }

    /**
     * Shows {@code item} at a point, flying along {@code motion}. With a look it gets the pack's mark and is turned as
     * the look says; without one it always faces the viewer.
     */
    public static ProjectileDisplay show(Location at, Vector motion, ItemStack item, ProjectileLook look, float scale) {
        if (look != null) {
            ItemMeta meta = item.getItemMeta();
            if (BukkitVisuals.applyItemLook(meta, null, look.mark())) {
                item.setItemMeta(meta);
            }
        }
        boolean pointed = look != null && look.way() == ProjectileLook.Way.POINTED;
        return spawn(turned(at, pointed ? motion : null), pointed, d -> {
            d.setItemStack(item);
            d.setBillboard(look == null ? Display.Billboard.CENTER : Display.Billboard.FIXED);
            d.setTransformation(new Transformation(new Vector3f(0, look == null ? 0 : look.lift(), 0), pointed ? new Quaternionf(TOP_AHEAD) : new Quaternionf(),
                    new Vector3f(scale), new Quaternionf()));
        });
    }

    /** Shows a thrown weapon, as big as it is when dropped; {@code radius} is half its thickness (see {@link #turn}). */
    public static ProjectileDisplay thrown(Location at, ItemStack item, Quaternionf turn, float radius) {
        ProjectileDisplay shown = spawn(turned(at, null), false, d -> {
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
            d.setInterpolationDuration(1);
        });
        shown.radius = radius;
        shown.turn(turn);
        return shown;
    }

    /**
     * Puts a flame behind one whose top points ahead: the game's own fire, lying on its side.
     * Returns it, or null for one that can't have any.
     */
    public BlockDisplay burn() {
        if (flame != null || !pointed || !entity.isValid()) {
            return flame;
        }
        flame = entity.getWorld().spawn(entity.getLocation(), BlockDisplay.class, d -> {
            d.setPersistent(false);
            d.setTeleportDuration(1);
            d.setViewRange(SEEN);
            d.setBlock(Material.FIRE.createBlockData());
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(flame(entity.getTransformation().getScale().y));
        });
        return flame;
    }

    /** The turn and size of the flame of a model this large: from its tail straight back. */
    static Transformation flame(float scale) {
        Quaternionf back = new Quaternionf().rotateX((float) -Math.PI / 2);
        Vector3f size = new Vector3f(FLAME_WIDTH, FLAME_LENGTH, FLAME_WIDTH).mul(scale);
        Vector3f foot = back.transform(new Vector3f(0.5f, 0, 0.5f).mul(size));
        return new Transformation(new Vector3f(0, 0, -TAIL * scale).sub(foot), back, size, new Quaternionf());
    }

    /** Turns a thrown weapon around its middle, which stays where it is: so high that it lies on the ground on its side. */
    public void turn(Quaternionf turn) {
        if (!entity.isValid()) {
            return;
        }
        Vector3f middle = turn.transform(new Vector3f(0, GROUND_MIDDLE, 0));
        entity.setInterpolationDelay(0);
        entity.setTransformation(new Transformation(new Vector3f(0, radius - OFF_GROUND, 0).sub(middle), new Quaternionf(turn),
                new Vector3f(1), new Quaternionf()));
    }

    private static ProjectileDisplay spawn(Location at, boolean pointed, Consumer<ItemDisplay> setup) {
        World world = at.getWorld();
        return new ProjectileDisplay(world.spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setTeleportDuration(1);
            d.setViewRange(SEEN);
            setup.accept(d);
        }), pointed);
    }

    /** The place, looking along {@code motion}; looking nowhere special for null or no motion. */
    static Location turned(Location at, Vector motion) {
        Location out = new Location(at.getWorld(), at.getX(), at.getY(), at.getZ());
        if (motion != null && motion.lengthSquared() > 1e-9) {
            out.setDirection(motion);
        }
        return out;
    }

    /** Moves it there. One whose top points ahead turns to where it goes, and keeps its direction when it stands still. */
    public void move(Location to) {
        if (!entity.isValid()) {
            return;
        }
        Location next = turned(to, null);
        if (pointed) {
            Location now = entity.getLocation();
            Vector way = to.toVector().subtract(now.toVector());
            next.setYaw(now.getYaw());
            next.setPitch(now.getPitch());
            if (way.lengthSquared() > 1e-9) {
                next.setDirection(way);
            }
        }
        entity.teleport(next);
        if (flame != null) {
            flame.teleport(next);
        }
    }

    public ItemDisplay entity() {
        return entity;
    }

    public void remove() {
        entity.remove();
        if (flame != null) {
            flame.remove();
        }
    }
}
