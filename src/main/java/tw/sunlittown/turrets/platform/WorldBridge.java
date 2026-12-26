package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.Collection;

/** The world access turrets need, kept small so tests can stand in for a real world. */
public interface WorldBridge {

    /** The world of that name, or null if it isn't loaded. */
    default org.bukkit.World world(String name) {
        return null;
    }

    /** False where mobs may not break anything (the game rule mobGriefing); they can't hurt armour stands there either. */
    default boolean mobGriefing(org.bukkit.World world) {
        return true;
    }

    /** True if the world exists and the chunk holding this block is loaded. */
    boolean isLoaded(BlockPos pos);

    /** Loads the chunk holding this block, if its world exists. */
    void load(BlockPos pos);

    /** True if the block at this position is the given material (by name, e.g. LODESTONE). */
    boolean isBlock(BlockPos pos, String material);

    void setAir(BlockPos pos);

    /** True if nothing solid is in the way there (air, grass, snow layers…), so the upper half of a turret fits. */
    default boolean isOpen(BlockPos pos) {
        return true;
    }

    /** The point turrets shoot from: the block's centre, {@code height} blocks above its bottom. */
    Location muzzle(BlockPos pos, double height);

    /** Living entities within {@code radius} of the point (a rough box search; exact distance is checked later). */
    Collection<LivingEntity> nearby(Location centre, double radius);

    /** True if no solid block stands between the point and the entity. */
    boolean clearLine(Location from, LivingEntity target);

    /** True if no solid block stands between the points. */
    default boolean clear(Location from, Location to) {
        return true;
    }

    /** True if there is nothing to stand on for this many blocks below the entity's feet. */
    default boolean clearBelow(org.bukkit.entity.Entity entity, double depth) {
        return false;
    }

    /** The game's own things in the air that an anti-air gun can shoot down. */
    default void airThreats(java.util.function.Consumer<tw.sunlittown.ironroost.target.AirThreat> to) {
    }

    void drop(BlockPos pos, ItemStack item);
}
