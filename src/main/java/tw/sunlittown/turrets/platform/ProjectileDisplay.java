package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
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
    private static final Quaternionf TOP_AHEAD = new Quaternionf().rotateX((float) Math.PI / 2);

    private final ItemDisplay entity;
    private final boolean pointed;

    private ProjectileDisplay(ItemDisplay entity, boolean pointed) {
        this.entity = entity;
        this.pointed = pointed;
    }

    /**
     * Shows {@code item} at a point, flying along {@code motion}. With a look it gets the pack's mark and is turned as
     * the look says; without one it always faces the viewer.
     */
    public static ProjectileDisplay show(Location at, Vector motion, ItemStack item, ProjectileLook look, float scale) {
        ProjectileLook.Way way = look == null ? ProjectileLook.Way.VIEWER : look.way();
        if (look != null) {
            ItemMeta meta = item.getItemMeta();
            if (BukkitVisuals.applyItemLook(meta, null, look.mark())) {
                item.setItemMeta(meta);
            }
        }
        boolean pointed = way == ProjectileLook.Way.POINTED;
        return spawn(turned(at, pointed ? motion : null), pointed, d -> {
            d.setItemStack(item);
            d.setBillboard(way == ProjectileLook.Way.VIEWER ? Display.Billboard.CENTER : Display.Billboard.FIXED);
            if (look != null && way == ProjectileLook.Way.VIEWER) {
                // lets the pack turn and size it in the model's own "fixed" display; the plain item looks the same
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            }
            d.setTransformation(new Transformation(new Vector3f(), pointed ? new Quaternionf(TOP_AHEAD) : new Quaternionf(),
                    new Vector3f(scale), new Quaternionf()));
        });
    }

    /** Shows an item the way it lies on the ground (a thrown weapon). */
    public static ProjectileDisplay thrown(Location at, ItemStack item) {
        return spawn(turned(at, null), false, d -> {
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
        });
    }

    private static ProjectileDisplay spawn(Location at, boolean pointed, Consumer<ItemDisplay> setup) {
        World world = at.getWorld();
        return new ProjectileDisplay(world.spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setTeleportDuration(1);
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
    }

    public ItemDisplay entity() {
        return entity;
    }

    public void remove() {
        entity.remove();
    }
}
